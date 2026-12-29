package io.github.codfish789.unilogin.audit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Independent JSONL security audit log ({@code logs/unilogin-audit.log}, RUNTIME.md
 * section 8). Writes are asynchronous on a single daemon thread with a bounded queue;
 * every record is one line, flushed after write. Rotation DAILY/SIZE/NONE with a bounded
 * number of backups. Callers must only pass safe metadata: never passwords, hashes,
 * salts, keys, nonces or connection credentials.
 */
public final class AuditLog {

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final Set<String> ALLOWED_EVENTS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("ADMIN_CMD", "TEMP_BAN", "UNBAN", "IDENTITY_CONFLICT", "MIGRATION",
                    "PREMIUM_RENAME", "PASSWORD_CHANGE", "LOGOUT", "REGISTER", "RESTORE_FAILURE", "SCHEMA_FAILURE")));
    private static final String REDACTED = "[REDACTED]";

    private final File gameDir;
    private final ThreadPoolExecutor executor;
    private volatile Settings settings;
    private volatile boolean closed;
    // writer state is only touched by the audit thread
    private BufferedWriter writer;
    private String openDay;
    private File openFile;
    private long openSize;

    public static final class Settings {
        public final boolean enabled;
        public final String path;
        public final String rotation;
        public final int maxFileSizeMb;
        public final int maxBackupFiles;

        public Settings(boolean enabled, String path, String rotation, int maxFileSizeMb, int maxBackupFiles) {
            this.enabled = enabled;
            this.path = path;
            this.rotation = rotation;
            this.maxFileSizeMb = maxFileSizeMb;
            this.maxBackupFiles = maxBackupFiles;
        }
    }

    public static final class Event {
        public final String event;
        public final String level;
        public final String actor;
        public final String actorUuid;
        public final String actorIp;
        public final String action;
        public final String target;
        public final String targetUuid;
        public final String result;
        public final String reason;
        public final Map<String, Object> detail;

        public Event(String event, String level, String actor, String actorUuid, String actorIp, String action,
                     String target, String targetUuid, String result, String reason, Map<String, Object> detail) {
            this.event = event;
            this.level = level == null ? "INFO" : level;
            this.actor = actor == null ? "SYSTEM" : actor;
            this.actorUuid = actorUuid;
            this.actorIp = actorIp;
            this.action = action;
            this.target = target;
            this.targetUuid = targetUuid;
            this.result = result == null ? "SUCCESS" : result;
            this.reason = reason;
            this.detail = detail;
        }
    }

    public AuditLog(File gameDir, Settings settings) {
        this.gameDir = gameDir;
        this.settings = settings;
        this.executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(4096), new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "UniLogin-Audit");
                t.setDaemon(true);
                return t;
            }
        }, new ThreadPoolExecutor.AbortPolicy());
    }

    /** Submit an audit record asynchronously. Never blocks or throws. */
    public void log(final Event event) {
        if (closed || event == null || event.event == null || !ALLOWED_EVENTS.contains(event.event)) {
            return;
        }
        final Settings s = settings;
        if (!s.enabled) {
            return;
        }
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    writeRecord(event, s);
                }
            });
        } catch (RejectedExecutionException e) {
            LOG.error("UniLogin audit queue is full; audit record '{}' was not written", event.event);
        }
    }

    /** Apply new settings (hot reload): flush/close the old writer, next record opens the new target. */
    public void reload(Settings newSettings) {
        if (closed) {
            return;
        }
        final Settings old = settings;
        settings = newSettings;
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    closeWriterQuietly();
                }
            });
        } catch (RejectedExecutionException e) {
            LOG.error("UniLogin audit queue is full during reload");
        }
    }

    private void writeRecord(Event e, Settings s) {
        try {
            ensureOpen(s);
            if (writer == null) {
                return;
            }
            JsonObject o = new JsonObject();
            long now = System.currentTimeMillis();
            o.addProperty("ts", now);
            o.addProperty("time", iso(now));
            o.addProperty("event", e.event);
            o.addProperty("level", e.level);
            o.addProperty("actor", scrubString(e.actor));
            o.addProperty("actorUuid", e.actorUuid);
            o.addProperty("actorIp", e.actorIp);
            o.addProperty("action", scrubString(e.action));
            o.addProperty("target", scrubString(e.target));
            o.addProperty("targetUuid", e.targetUuid);
            o.addProperty("result", e.result);
            o.addProperty("reason", scrubString(e.reason));
            JsonObject detail = new JsonObject();
            if (e.detail != null) {
                for (Map.Entry<String, Object> d : e.detail.entrySet()) {
                    String k = d.getKey();
                    if (k == null) {
                        continue;
                    }
                    if (isSensitiveKey(k)) {
                        detail.addProperty(k, REDACTED);
                        continue;
                    }
                    Object v = d.getValue();
                    if (v == null) {
                        detail.add(k, com.google.gson.JsonNull.INSTANCE);
                    } else if (v instanceof Number) {
                        detail.addProperty(k, (Number) v);
                    } else if (v instanceof Boolean) {
                        detail.addProperty(k, (Boolean) v);
                    } else {
                        detail.addProperty(k, scrubString(String.valueOf(v)));
                    }
                }
            }
            o.add("detail", detail);
            String line = GSON.toJson(o);
            writer.write(line);
            writer.write('\n');
            writer.flush();
            openSize += line.length() + 1;
        } catch (IOException ex) {
            LOG.error("UniLogin audit write failed ({}); record '{}' was lost", ex.getClass().getSimpleName(), e.event);
            closeWriterQuietly();
        } catch (RuntimeException ex) {
            LOG.error("UniLogin audit write failed ({}); record '{}' was lost", ex.getClass().getSimpleName(), e.event);
            closeWriterQuietly();
        }
    }

    private void ensureOpen(Settings s) throws IOException {
        File file = resolveFile(s.path);
        String day = utcDay(System.currentTimeMillis());
        if (writer != null && openFile != null && openFile.equals(file)) {
            boolean rotate = false;
            if ("DAILY".equals(s.rotation) && openDay != null && !openDay.equals(day)) {
                rotate = true;
            }
            if ("SIZE".equals(s.rotation) && s.maxFileSizeMb > 0 && openSize >= s.maxFileSizeMb * 1024L * 1024L) {
                rotate = true;
            }
            if (!rotate) {
                return;
            }
            closeWriterQuietly();
            File backup = nextBackup(file);
            if (backup != null && !file.renameTo(backup)) {
                LOG.error("UniLogin audit rotation failed; continuing on the active file");
            }
            pruneBackups(file, s.maxBackupFiles);
        }
        if (writer == null) {
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("cannot create audit directory");
            }
            writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8));
            openFile = file;
            openSize = file.length();
            openDay = day;
        }
    }

    private File resolveFile(String path) {
        File f = new File(gameDir, path);
        if (!f.isAbsolute()) {
            f = new File(gameDir, path);
        }
        return f;
    }

    private File nextBackup(File active) {
        String base = active.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        File dir = active.getParentFile();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
        File candidate = new File(dir, base + "-" + stamp + ".log");
        int n = 1;
        while (candidate.exists()) {
            candidate = new File(dir, base + "-" + stamp + "-" + n + ".log");
            n++;
        }
        return candidate;
    }

    private void pruneBackups(File active, int maxBackups) {
        File dir = active.getParentFile();
        if (dir == null) {
            return;
        }
        String base = active.getName();
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        final String prefix = base + "-";
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        List<File> backups = new ArrayList<File>();
        for (File f : files) {
            if (f.isFile() && f.getName().startsWith(prefix) && f.getName().endsWith(".log")) {
                backups.add(f);
            }
        }
        if (backups.size() <= maxBackups) {
            return;
        }
        java.util.Collections.sort(backups, new java.util.Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        int remove = backups.size() - maxBackups;
        for (int i = 0; i < remove; i++) {
            backups.get(i).delete();
        }
    }

    private static boolean isSensitiveKey(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return k.contains("password") || k.contains("passwd") || k.equals("pwd")
                || k.contains("secret") || k.contains("hash") || k.contains("salt")
                || k.contains("nonce") || k.contains("privatekey") || k.contains("aeskey")
                || k.contains("token") || k.contains("credential");
    }

    private static String scrubString(String value) {
        if (value == null) {
            return null;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.contains("$unilogin$") || lower.contains("$2a$") || lower.contains("$2b$")
                || lower.contains("$2y$") || lower.contains("password=") || lower.contains("passwd=")) {
            return REDACTED;
        }
        return value;
    }

    private synchronized void closeWriterQuietly() {
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException ignored) {
                // ignored
            }
            writer = null;
            openFile = null;
        }
    }

    public static String iso(long epochMs) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        f.setTimeZone(UTC);
        return f.format(new Date(epochMs));
    }

    public static String utcDay(long epochMs) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        f.setTimeZone(UTC);
        return f.format(new Date(epochMs));
    }

    /** Drain, flush and close the audit writer. Bounded wait; never throws. */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            try {
                executor.execute(new Runnable() {
                    @Override
                    public void run() {
                        closeWriterQuietly();
                    }
                });
            } catch (RejectedExecutionException ignored) {
                // queue full or already stopped; writer closed below
            }
            executor.shutdown();
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                LOG.warn("UniLogin audit: close timed out; pending audit records may be lost");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        } catch (RuntimeException ignored) {
            // ignored
        }
        closeWriterQuietly();
    }

    static List<String> fixedEvents() {
        return new ArrayList<String>(ALLOWED_EVENTS);
    }
}
