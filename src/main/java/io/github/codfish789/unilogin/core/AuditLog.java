package io.github.codfish789.unilogin.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Independent JSONL audit log (RUNTIME.md §8): {@code logs/unilogin-audit.log}, written by a
 * dedicated daemon thread with a bounded queue, flushed and forced per record, daily/size rotation.
 * Records contain only safe metadata — never passwords, hashes, salts, keys, nonces or NBT.
 */
public final class AuditLog implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter BACKUP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    // serializeNulls(): RUNTIME §8 requires every record to contain ALL fixed keys; unknown/not-applicable
    // values must be present as JSON null (Gson omits JsonNull members by default).
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final int QUEUE_CAPACITY = 4096;
    /**
     * RUNTIME §8 event enum (11 names). Records with any other event name are refused so
     * implementation-only events (e.g. LOGIN_FAILED, PURGE) cannot leak into the audit file.
     */
    public static final Set<String> ALLOWED_EVENTS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "ADMIN_CMD", "TEMP_BAN", "UNBAN", "IDENTITY_CONFLICT", "MIGRATION", "PREMIUM_RENAME",
            "PASSWORD_CHANGE", "LOGOUT", "REGISTER", "RESTORE_FAILURE", "SCHEMA_FAILURE")));

    private final Path gameDir;
    private final Object lock = new Object();
    private Config cfg;
    private BlockingQueue<String> queue;
    private Thread thread;
    private volatile boolean running;
    private volatile boolean enabled;

    private FileChannel channel;
    private String currentDay;
    private long currentSize;
    private Path activePath;

    public AuditLog(Path gameDir, Config cfg) {
        this.gameDir = gameDir;
        this.cfg = cfg;
        open();
    }

    private void open() {
        synchronized (lock) {
            enabled = cfg.auditEnabled;
            queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
            running = true;
            activePath = gameDir.resolve(cfg.auditPath).normalize();
            try {
                if (activePath.getParent() != null) {
                    Files.createDirectories(activePath.getParent());
                }
            } catch (Exception e) {
                LOG.error("UniLogin: cannot create audit log directory ({})", e.getClass().getSimpleName());
            }
            thread = new Thread(this::loop, "UniLogin-Audit");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** Applies a new audit config (path/rotation/limits/enabled): closes old writer and reopens. */
    public void reconfigure(Config newCfg) {
        synchronized (lock) {
            Config old = this.cfg;
            this.cfg = newCfg;
            boolean pathChanged = !old.auditPath.equals(newCfg.auditPath);
            boolean enabledChanged = old.auditEnabled != newCfg.auditEnabled;
            if (!pathChanged && !enabledChanged) {
                return;
            }
            closeWriter();
            enabled = newCfg.auditEnabled;
            activePath = gameDir.resolve(newCfg.auditPath).normalize();
            try {
                if (activePath.getParent() != null) {
                    Files.createDirectories(activePath.getParent());
                }
            } catch (Exception e) {
                LOG.error("UniLogin: cannot create audit log directory ({})", e.getClass().getSimpleName());
            }
        }
    }

    /** Enqueues one audit record. Safe to call from any thread; never blocks on disk I/O. */
    public void record(String event, String level, String actor, String actorUuid, String actorIp,
                       String action, String target, String targetUuid, String result, String reason,
                       Map<String, Object> detail) {
        if (event == null || !ALLOWED_EVENTS.contains(event)) {
            LOG.error("UniLogin: refused audit record with non-contract event name '{}' (RUNTIME §8 enum only)", event);
            return;
        }
        if (!enabled) {
            return;
        }
        long now = System.currentTimeMillis();
        JsonObject o = new JsonObject();
        o.addProperty("ts", now);
        o.addProperty("time", TS.format(Instant.ofEpochMilli(now)));
        o.addProperty("event", event);
        o.addProperty("level", level == null ? "INFO" : level);
        o.addProperty("actor", actor == null ? "SYSTEM" : actor);
        o.addProperty("actorUuid", actorUuid);
        o.addProperty("actorIp", actorIp);
        o.addProperty("action", action);
        o.addProperty("target", target);
        o.addProperty("targetUuid", targetUuid);
        o.addProperty("result", result == null ? "SUCCESS" : result);
        o.addProperty("reason", reason);
        o.add("detail", GSON.toJsonTree(detail == null ? java.util.Collections.emptyMap() : detail));
        String line = GSON.toJson(o) + "\n";
        BlockingQueue<String> q = queue;
        if (q != null && !q.offer(line)) {
            LOG.error("UniLogin: audit queue full; a record was not enqueued (event={})", event);
        }
    }

    private void loop() {
        while (running || (queue != null && !queue.isEmpty())) {
            String line;
            try {
                line = queue.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (line == null) {
                continue;
            }
            writeLine(line);
        }
        closeWriter();
    }

    private void writeLine(String line) {
        synchronized (lock) {
            if (!enabled) {
                return;
            }
            try {
                rotateIfNeeded(line.length());
                if (channel == null || !channel.isOpen()) {
                    channel = FileChannel.open(activePath, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
                    currentSize = channel.size();
                }
                byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
                ByteBuffer buf = ByteBuffer.wrap(bytes);
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
                channel.force(false);
                currentSize += bytes.length;
            } catch (Exception e) {
                LOG.error("UniLogin: audit write failed ({}); retrying once", e.getClass().getSimpleName());
                try {
                    closeWriter();
                    Files.createDirectories(activePath.getParent());
                    Files.write(activePath, line.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (Exception e2) {
                    LOG.error("UniLogin: audit write failed again ({}); record lost", e2.getClass().getSimpleName());
                }
            }
        }
    }

    private void rotateIfNeeded(int incomingBytes) {
        String mode = cfg.auditRotation == null ? "DAILY" : cfg.auditRotation;
        String today = DAY.format(Instant.now());
        boolean rotate = false;
        long size = currentSize;
        if (channel != null && channel.isOpen()) {
            try {
                size = channel.size();
            } catch (IOException ignored) {
                // keep last known size
            }
        } else {
            currentSize = 0;
            size = 0;
            try {
                if (Files.exists(activePath)) {
                    size = Files.size(activePath);
                }
            } catch (IOException ignored) {
                // ignore
            }
        }
        if ("DAILY".equals(mode)) {
            if (currentDay == null) {
                currentDay = today;
                // If an existing active file is from an earlier day, rotate it before first write.
                long mtime = 0;
                try {
                    if (Files.exists(activePath)) {
                        mtime = Files.getLastModifiedTime(activePath).toMillis();
                    }
                } catch (IOException ignored) {
                    // ignore
                }
                if (mtime > 0 && !DAY.format(Instant.ofEpochMilli(mtime)).equals(today)) {
                    currentDay = DAY.format(Instant.ofEpochMilli(mtime));
                    rotate = true;
                }
            } else if (!currentDay.equals(today)) {
                rotate = true;
            }
        } else if ("SIZE".equals(mode)) {
            long limit = Math.max(1L, cfg.auditMaxFileSizeMb) * 1024L * 1024L;
            if (size + incomingBytes > limit && size > 0) {
                rotate = true;
            }
        }
        if (rotate) {
            rotateNow();
            currentDay = today;
        }
    }

    private static String[] filenameStemAndExt(Path path) {
        String fileName = (path == null || path.getFileName() == null)
                ? "unilogin-audit.log"
                : path.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        if (dot > 0 && dot < fileName.length() - 1) {
            return new String[]{fileName.substring(0, dot), fileName.substring(dot)};
        }
        return new String[]{fileName, ""};
    }

    private void rotateNow() {
        closeWriter();
        if (activePath == null || !Files.exists(activePath)) {
            return;
        }
        String[] se = filenameStemAndExt(activePath);
        String stem = se[0];
        String ext = se[1];
        String base = stem + "-" + BACKUP.format(Instant.now());
        Path dir = activePath.getParent();
        String name = base + ext;
        Path target = dir.resolve(name);
        int n = 1;
        while (Files.exists(target)) {
            target = dir.resolve(base + "-" + n + ext);
            n++;
        }
        try {
            Files.move(activePath, target);
        } catch (IOException e) {
            LOG.error("UniLogin: audit rotation failed ({}); continuing with active file", e.getClass().getSimpleName());
            return;
        }
        pruneBackups(dir);
    }

    private void pruneBackups(Path dir) {
        int keep = Math.max(0, cfg.auditMaxBackupFiles);
        String[] se = filenameStemAndExt(activePath);
        String prefix = se[0] + "-";
        String ext = se[1];
        String activeName = activePath != null && activePath.getFileName() != null
                ? activePath.getFileName().toString() : "";
        try (java.util.stream.Stream<Path> s = Files.list(dir)) {
            List<Path> backups = new ArrayList<>();
            s.filter(p -> {
                String n = p.getFileName().toString();
                return !n.equals(activeName) && n.startsWith(prefix) && n.endsWith(ext);
            }).forEach(backups::add);
            backups.sort(Comparator.comparingLong(p -> {
                try {
                    return Files.getLastModifiedTime(p).toMillis();
                } catch (IOException e) {
                    return 0L;
                }
            }));
            int excess = backups.size() - keep;
            for (int i = 0; i < excess && i < backups.size(); i++) {
                try {
                    Files.deleteIfExists(backups.get(i));
                } catch (IOException ignored) {
                    // ignore
                }
            }
        } catch (IOException ignored) {
            // ignore listing failure
        }
    }

    private void closeWriter() {
        if (channel != null) {
            try {
                channel.force(false);
                channel.close();
            } catch (Exception ignored) {
                // ignore
            }
            channel = null;
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            running = false;
        }
        Thread t = thread;
        if (t != null) {
            try {
                t.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        closeWriter();
    }
}
