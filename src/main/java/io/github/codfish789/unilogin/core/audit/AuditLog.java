package io.github.codfish789.unilogin.core.audit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;

import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Independent JSONL audit log ({@code logs/unilogin-audit.log}) written asynchronously by a single
 * daemon thread ({@code UniLogin-Audit}). Every record contains all fixed keys; detail is safe
 * metadata only (sensitive keys are dropped defensively). Supports DAILY / SIZE / NONE rotation.
 */
public final class AuditLog implements AutoCloseable {
    public static final int FIELD_COUNT = 13;

    /** Contract event enum (RUNTIME §8). Records with any other event name are rejected. */
    public static final Set<String> ALLOWED_EVENTS = io.github.codfish789.unilogin.core.util.J8.set("ADMIN_CMD", "TEMP_BAN", "UNBAN", "IDENTITY_CONFLICT",
            "MIGRATION", "PREMIUM_RENAME", "PASSWORD_CHANGE", "LOGOUT", "REGISTER", "RESTORE_FAILURE", "SCHEMA_FAILURE");

    private static final Set<String> ALLOWED_LEVELS = io.github.codfish789.unilogin.core.util.J8.set("INFO", "WARN", "ERROR");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC);

    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    private static final class Record {
        final Map<String, Object> fields;

        Record(Map<String, Object> fields) {
            this.fields = fields;
        }
    }

    private static final class Settings {
        final boolean enabled;
        final Path file;
        final String rotation;
        final long maxBytes;
        final int maxBackups;

        Settings(boolean enabled, Path file, String rotation, long maxBytes, int maxBackups) {
            this.enabled = enabled;
            this.file = file;
            this.rotation = rotation;
            this.maxBytes = maxBytes;
            this.maxBackups = maxBackups;
        }
    }

    private volatile Settings settings;
    private final Consumer<String> warn;
    private final Consumer<String> error;
    private final BlockingQueue<Record> queue = new ArrayBlockingQueue<>(8192);
    private final AtomicInteger pending = new AtomicInteger();
    private final Object drainMonitor = new Object();
    private final Thread writerThread;
    private volatile boolean running = true;
    private BufferedWriter writer;
    private String currentDayKey;

    public AuditLog(UniLoginConfig.Audit cfg, Path gameDir, Consumer<String> warn, Consumer<String> error) {
        this.warn = warn == null ? s -> { } : warn;
        this.error = error == null ? s -> { } : error;
        this.settings = toSettings(cfg, gameDir);
        this.writerThread = new Thread(this::loop, "UniLogin-Audit");
        this.writerThread.setDaemon(true);
        this.writerThread.start();
    }

    private static Settings toSettings(UniLoginConfig.Audit cfg, Path gameDir) {
        Path p = gameDir.resolve(cfg.path).normalize();
        return new Settings(cfg.enabled, p, cfg.rotation, cfg.maxFileSizeMb * 1024L * 1024L, cfg.maxBackupFiles);
    }

    /** Applies a reloaded audit configuration (reopen/rotation settings take effect on the next record). */
    public void reload(UniLoginConfig.Audit cfg, Path gameDir) {
        this.settings = toSettings(cfg, gameDir);
        // Force close of the current writer so the new path/rotation applies.
        submit(new Record(null));
    }

    /**
     * Queues an audit record. Fixed keys: ts, time, event, level, actor, actorUuid, actorIp,
     * action, target, targetUuid, result, reason, detail.
     */
    public void log(String event, String level, String actor, String actorUuid, String actorIp, String action,
                    String target, String targetUuid, String result, String reason, Map<String, Object> detail) {
        if (event == null || !ALLOWED_EVENTS.contains(event)) {
            error.accept("audit: unknown event type dropped (not in RUNTIME §8 enum): " + event);
            return;
        }
        if (level == null || !ALLOWED_LEVELS.contains(level)) {
            level = "INFO";
        }
        long now = System.currentTimeMillis();
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("ts", now);
        f.put("time", ISO.format(Instant.ofEpochMilli(now)));
        f.put("event", event);
        f.put("level", level == null ? "INFO" : level);
        f.put("actor", actor == null ? "SYSTEM" : actor);
        f.put("actorUuid", actorUuid);
        f.put("actorIp", actorIp);
        f.put("action", action);
        f.put("target", target);
        f.put("targetUuid", targetUuid);
        f.put("result", result);
        f.put("reason", reason);
        f.put("detail", sanitizeDetail(detail));
        submit(new Record(f));
    }

    private void submit(Record r) {
        pending.incrementAndGet();
        if (!queue.offer(r)) {
            pending.decrementAndGet();
            error.accept("audit queue saturated; record dropped");
            return;
        }
    }

    private static Map<String, Object> sanitizeDetail(Map<String, Object> detail) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (detail == null) {
            return out;
        }
        for (Map.Entry<String, Object> e : detail.entrySet()) {
            String k = e.getKey();
            if (k == null) {
                continue;
            }
            String kl = k.toLowerCase(java.util.Locale.ROOT);
            if (kl.contains("password") || kl.contains("hash") || kl.contains("salt") || kl.contains("secret")
                    || kl.contains("token") || kl.contains("nonce") || kl.contains("privatekey")) {
                continue;
            }
            Object v = e.getValue();
            if (v == null || v instanceof Number || v instanceof Boolean) {
                out.put(k, v);
            } else if (v instanceof String) {
                out.put(k, clean((String) v));
            } else {
                out.put(k, clean(String.valueOf(v)));
            }
        }
        return out;
    }

    private static String clean(String s) {
        StringBuilder sb = new StringBuilder(Math.min(s.length(), 512));
        for (int i = 0; i < s.length() && sb.length() < 512; i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t' || c >= 0x20) {
                sb.append(c);
            } else {
                sb.append('?');
            }
        }
        return sb.toString();
    }

    private void loop() {
        while (running || !queue.isEmpty()) {
            Record r;
            try {
                r = queue.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (r == null) {
                continue;
            }
            try {
                if (r.fields == null) {
                    // reload marker: close current writer so the next record opens with fresh settings
                    closeWriter();
                } else if (settings.enabled) {
                    writeRecord(r);
                }
            } catch (Throwable t) {
                error.accept("audit write failed: " + t.getClass().getSimpleName());
            } finally {
                if (pending.decrementAndGet() <= 0) {
                    synchronized (drainMonitor) {
                        drainMonitor.notifyAll();
                    }
                }
            }
        }
        closeWriter();
    }

    private void writeRecord(Record r) throws IOException {
        Settings s = settings;
        Path file = s.file;
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        String dayKey = ZonedDateTime.now(ZoneOffset.UTC).toLocalDate().toString();
        if (writer != null && "DAILY".equals(s.rotation) && currentDayKey != null && !currentDayKey.equals(dayKey)) {
            rotate(file, s);
        }
        if (writer != null && "SIZE".equals(s.rotation) && Files.exists(file) && Files.size(file) >= s.maxBytes) {
            rotate(file, s);
        }
        if (writer == null) {
            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file.toFile(), true), StandardCharsets.UTF_8));
            currentDayKey = dayKey;
        }
        String line = GSON.toJson(r.fields);
        try {
            writer.write(line);
            writer.write('\n');
            writer.flush();
        } catch (IOException e) {
            // Retry once as required by RUNTIME 8; then report.
            try {
                closeWriter();
                writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file.toFile(), true), StandardCharsets.UTF_8));
                writer.write(line);
                writer.write('\n');
                writer.flush();
            } catch (IOException e2) {
                closeWriter();
                throw e2;
            }
        }
    }

    private void rotate(Path file, Settings s) {
        closeWriter();
        try {
            if (!Files.exists(file)) {
                return;
            }
            String base = file.getFileName().toString();
            String stem = base.endsWith(".log") ? base.substring(0, base.length() - 4) : base;
            String stamp = STAMP.format(ZonedDateTime.now(ZoneOffset.UTC));
            Path dir = file.getParent();
            Path target = dir.resolve(stem + "-" + stamp + ".log");
            int n = 1;
            while (Files.exists(target)) {
                target = dir.resolve(stem + "-" + stamp + "-" + n + ".log");
                n++;
            }
            Files.move(file, target);
            pruneBackups(dir, stem, s.maxBackups);
        } catch (IOException e) {
            error.accept("audit rotation failed: " + e.getClass().getSimpleName());
        }
    }

    private void pruneBackups(Path dir, String stem, int maxBackups) {
        if (dir == null) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, stem + "-*.log")) {
            List<Path> backups = new ArrayList<>();
            for (Path p : stream) {
                backups.add(p);
            }
            backups.sort(java.util.Comparator.comparing(p -> p.getFileName().toString()));
            int excess = backups.size() - Math.max(0, maxBackups);
            for (int i = 0; i < excess && i < backups.size(); i++) {
                try {
                    Files.deleteIfExists(backups.get(i));
                } catch (IOException e) {
                    warn.accept("could not delete old audit backup: " + e.getClass().getSimpleName());
                }
            }
        } catch (IOException e) {
            warn.accept("could not enumerate audit backups: " + e.getClass().getSimpleName());
        }
    }

    private void closeWriter() {
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException ignored) {
                // ignore
            }
            writer = null;
        }
    }

    /** Waits until all queued records have been written (bounded); intended for tests and shutdown. */
    public boolean flushAndWait(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (drainMonitor) {
            while (pending.get() > 0) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    return false;
                }
                try {
                    drainMonitor.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        }
    }

    @Override
    public void close() {
        flushAndWait(2000);
        running = false;
        writerThread.interrupt();
        try {
            writerThread.join(1500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        closeWriter();
    }
}
