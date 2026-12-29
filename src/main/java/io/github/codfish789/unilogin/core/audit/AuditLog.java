package io.github.codfish789.unilogin.core.audit;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * Asynchronous JSONL audit writer (RUNTIME.md §8). All records contain the fixed field set; the
 * writer only accepts already-sanitized metadata. Writes/flushes on a dedicated daemon thread.
 */
public final class AuditLog implements AutoCloseable {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final DateTimeFormatter ISO = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    /** L-01: Allowlisted UniLogin audit event names. */
    public static final Set<String> ALLOWED_EVENTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "REGISTER", "LOGIN", "AUTH_SUCCESS", "AUTH_FAILURE", "LOGOUT", "PASSWORD_CHANGE",
            "TEMP_BAN", "UNBAN", "ADMIN_CMD", "IDENTITY_CONFLICT", "ALREADY_ONLINE",
            "RESTORE_FAILURE", "PREMIUM_RENAME", "MIGRATION", "VOID_RESCUE",
            "CONFIG_RELOAD", "PURGE", "PROTOCOL_VIOLATION")));

    private final Path file;
    private final boolean enabled;
    private final String rotation;
    private final long maxBytes;
    private final int maxBackups;
    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>(4096);
    private final Thread writer;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong errors = new AtomicLong();

    public AuditLog(Path gameDir, boolean enabled, String path, String rotation, int maxFileSizeMb, int maxBackupFiles) {
        this.file = gameDir.resolve(path == null || path.trim().isEmpty() ? "logs/unilogin-audit.log" : path).normalize();
        this.enabled = enabled;
        this.rotation = rotation == null ? "NONE" : rotation.toUpperCase(Locale.ROOT);
        this.maxBytes = Math.max(1L, maxFileSizeMb) * 1024L * 1024L;
        this.maxBackups = Math.max(0, maxBackupFiles);
        this.writer = new Thread(this::writerLoop, "UniLogin-Audit");
        this.writer.setDaemon(true);
        this.writer.start();
    }

    public Path file() {
        return file;
    }

    private static boolean isSecretKey(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("password") || lower.contains("passwd") || lower.contains("secret")
                || lower.contains("token") || lower.contains("hash") || lower.contains("credential")
                || lower.contains("privatekey") || lower.contains("aeskey");
    }

    private static String scrubValue(String value) {
        if (value == null) {
            return null;
        }
        if (value.contains("$unilogin$bcrypt-sha256$") || value.contains("$2a$")
                || value.contains("$2b$") || value.contains("$2y$")) {
            return "[REDACTED]";
        }
        return value;
    }

    public void record(String level, String event, String actor, String actorUuid, String actorIp, String action,
                       String target, String targetUuid, String result, String reason, Map<String, Object> detail) {
        if (!enabled || !running.get()) {
            return;
        }
        if (event == null || !ALLOWED_EVENTS.contains(event)) {
            LOG.warn("UniLogin audit rejected unknown event name");
            return;
        }
        long ts = System.currentTimeMillis();
        JsonObject o = new JsonObject();
        o.addProperty("ts", ts);
        o.addProperty("time", ISO.format(Instant.ofEpochMilli(ts)));
        o.addProperty("event", event);
        o.addProperty("level", level == null ? "INFO" : level);
        o.addProperty("actor", actor == null ? "SYSTEM" : actor);
        o.addProperty("actorUuid", actorUuid);
        o.addProperty("actorIp", actorIp);
        o.addProperty("action", scrubValue(action));
        o.addProperty("target", target);
        o.addProperty("targetUuid", targetUuid);
        o.addProperty("result", result == null ? "SUCCESS" : result);
        o.addProperty("reason", scrubValue(reason));
        JsonObject d = new JsonObject();
        if (detail != null) {
            for (Map.Entry<String, Object> e : detail.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) {
                    continue;
                }
                if (isSecretKey(e.getKey())) {
                    d.addProperty(e.getKey(), "[REDACTED]");
                    continue;
                }
                Object v = e.getValue();
                if (v instanceof Number) {
                    d.addProperty(e.getKey(), (Number) v);
                } else if (v instanceof Boolean) {
                    d.addProperty(e.getKey(), (Boolean) v);
                } else {
                    d.addProperty(e.getKey(), scrubValue(String.valueOf(v)));
                }
            }
        }
        o.add("detail", d);
        String line = GSON.toJson(o);
        if (!queue.offer(line)) {
            if (dropped.incrementAndGet() == 1) {
                LOG.error("UniLogin audit queue saturated; dropping audit records");
            }
        }
    }

    public static Map<String, Object> detail(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static void closeQuietly(BufferedWriter w) {
        if (w != null) {
            try {
                w.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private void writerLoop() {
        BufferedWriter out = null;
        String currentDay = null;
        long lastSizeCheck = 0;
        while (running.get() || !queue.isEmpty()) {
            try {
                String line = queue.poll(200, TimeUnit.MILLISECONDS);
                if (line == null) {
                    if (out != null) {
                        try {
                            out.flush();
                        } catch (IOException e) {
                            closeQuietly(out);
                            out = null;
                            if (errors.incrementAndGet() == 1) {
                                LOG.error("UniLogin audit flush failed: {}", e.getClass().getSimpleName());
                            }
                        }
                    }
                    continue;
                }
                boolean written = false;
                for (int attempt = 0; attempt < 2 && !written; attempt++) {
                    try {
                        if (out == null) {
                            out = open(true);
                            currentDay = Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString();
                        } else {
                            long now = System.currentTimeMillis();
                            boolean daily = "DAILY".equals(rotation)
                                    && !currentDay.equals(Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString());
                            boolean size = "SIZE".equals(rotation) && now - lastSizeCheck > 500 && Files.exists(file)
                                    && Files.size(file) >= maxBytes;
                            if (daily || size) {
                                out.flush();
                                out.close();
                                out = null;
                                rotate();
                                out = open(true);
                                currentDay = Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString();
                                lastSizeCheck = now;
                            }
                        }
                        out.write(line);
                        out.newLine();
                        out.flush();
                        written = true;
                    } catch (IOException e) {
                        closeQuietly(out);
                        out = null;
                        if (attempt == 1 && errors.incrementAndGet() == 1) {
                            LOG.error("UniLogin audit write failed: {}", e.getClass().getSimpleName());
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (out != null) {
            try {
                out.flush();
                out.close();
            } catch (IOException ignored) {
                // best effort on shutdown
            }
        }
    }

    private BufferedWriter open(boolean append) throws IOException {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        return Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING);
    }

    private void rotate() {
        try {
            if (!Files.exists(file)) {
                return;
            }
            String base = file.getFileName().toString();
            int dot = base.lastIndexOf('.');
            String stem = dot > 0 ? base.substring(0, dot) : base;
            String ext = dot > 0 ? base.substring(dot) : ".log";
            String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.now());
            Path target = file.resolveSibling(stem + "-" + stamp + ext);
            int n = 1;
            while (Files.exists(target)) {
                target = file.resolveSibling(stem + "-" + stamp + "-" + (n++) + ext);
            }
            Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
            // Retain only the newest maxBackups rotated files.
            if (maxBackups >= 0) {
                Path dir = file.getParent();
                if (dir != null) {
                    java.util.List<Path> rotated = new java.util.ArrayList<>();
                    try (java.nio.file.DirectoryStream<Path> ds = Files.newDirectoryStream(dir, stem + "-*" + ext)) {
                        for (Path p : ds) {
                            rotated.add(p);
                        }
                    }
                    rotated.sort(java.util.Comparator.comparing(p -> p.getFileName().toString()));
                    while (rotated.size() > maxBackups) {
                        Files.deleteIfExists(rotated.remove(0));
                    }
                }
            }
        } catch (IOException e) {
            LOG.error("UniLogin audit rotation failed: {}", e.getClass().getSimpleName());
        }
    }

    @Override
    public void close() {
        if (running.compareAndSet(true, false)) {
            try {
                writer.join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
