package io.github.codfish789.unilogin.core.storage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import io.github.codfish789.unilogin.core.config.Config;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * JDBC storage core for UniLogin Schema v1. All database work runs on one bounded single-thread
 * queue (serialised writes, non-blocking callers). SQLite is the default and applies the mandatory
 * WAL pragmas; H2/MySQL/MariaDB/PostgreSQL use the DDL extracted verbatim from SCHEMA.md 搂4.
 */
public final class Storage implements AutoCloseable {
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    public static final class NewAccount {
        public String usernameLower;
        public String usernameCanonical;
        public String uuid;
        public String offlineUuid;
        public String authSource;
        public String passwordHash;
        public String registerIp;
        public long registerTime;
        public long lastLoginTime;
        public String lastLoginIp;
        public long passwordUpdatedAt;
        public String sessionIp;
        public long sessionExpireTime;
        public long sessionEpoch;
    }

    public static final class FailureOutcome {
        public int accountFailed;
        public long accountBanUntil;
        public int ipFailed;
        public long ipBanUntil;
        public boolean accountBanned;
        public boolean ipBanned;
    }

    public static final class FailureUpdate {
        public int failedAttempts;
        public long firstFailTime;
        public long banUntil;
    }

    private final Config config;
    private final Path gameDir;
    private final String type;
    private final String prefix;
    private final ExecutorService executor;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Connection connection;
    private volatile String sqliteSynchronous = "NORMAL";
    private long reconnectDelay;
    private long nextReconnectAt;

    public Storage(Config config, Path gameDir) {
        this.config = config;
        this.gameDir = gameDir;
        this.type = config.storage.type == null ? "SQLITE" : config.storage.type.toUpperCase(Locale.ROOT);
        String p = config.storage.tablePrefix == null ? "unilogin_" : config.storage.tablePrefix;
        this.prefix = p.matches("^[a-z][a-z0-9_]{0,15}$") ? p : "unilogin_";
        this.reconnectDelay = Math.max(100, config.storage.reconnect.initialDelayMs);
        int capacity = Math.max(16, config.storage.writeQueue.capacity);
        this.executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(capacity), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "UniLogin-DB");
                        t.setDaemon(true);
                        return t;
                    }
                }, new ThreadPoolExecutor.AbortPolicy());
    }

    public String backendType() {
        return type;
    }

    /** Opens the database, applies PRAGMAs and creates/migrates schema v1. Blocking; call at startup. */
    public void open() {
        if ("SQLITE".equals(type) || "H2".equals(type)) {
            ensureParentDirectory();
        }
        try {
            submit(() -> {
                ensureConnection();
                initSchema();
                return null;
            }).get(20, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            throw c instanceof StorageException ? (StorageException) c : new StorageException("storage open failed", c);
        } catch (Exception e) {
            throw new StorageException("storage open failed", e);
        }
    }

    private void ensureParentDirectory() {
        try {
            Path target;
            if ("SQLITE".equals(type)) {
                target = resolvePath(config.storage.sqlite.file);
            } else {
                target = resolvePath(config.storage.h2.file).resolveSibling(resolvePath(config.storage.h2.file)
                        .getFileName().toString() + ".mv.db");
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (Exception e) {
            throw new StorageException("cannot create storage directory");
        }
    }

    private Path resolvePath(String configured) {
        String s = configured == null || configured.trim().isEmpty()
                ? ("H2".equals(type) ? "config/unilogin/unilogin-h2" : "config/unilogin/unilogin.db") : configured;
        Path p = Paths.get(s);
        return p.isAbsolute() ? p.normalize() : gameDir.resolve(p).normalize();
    }

    private Connection connect() throws Exception {
        String driverNames;
        String url;
        Properties props = new Properties();
        switch (type) {
            case "SQLITE":
                tryLoad("io.github.codfish789.unilogin.libs.sqlite.JDBC", "org.sqlite.JDBC");
                url = "jdbc:sqlite:" + resolvePath(config.storage.sqlite.file).toString().replace('\\', '/');
                break;
            case "H2":
                tryLoad("io.github.codfish789.unilogin.libs.h2.Driver", "org.h2.Driver");
                Files.createDirectories(resolvePath(config.storage.h2.file).getParent());
                url = "jdbc:h2:file:" + resolvePath(config.storage.h2.file).toString().replace('\\', '/');
                props.setProperty("user", "sa");
                props.setProperty("password", "");
                break;
            case "MYSQL":
                tryLoad("io.github.codfish789.unilogin.libs.mysql.cj.jdbc.Driver", "com.mysql.cj.jdbc.Driver");
                url = requireJdbcUrl();
                props.setProperty("user", nullToEmpty(config.storage.jdbc.username));
                props.setProperty("password", nullToEmpty(config.storage.jdbc.password));
                break;
            case "MARIADB":
                tryLoad("io.github.codfish789.unilogin.libs.mariadb.jdbc.Driver", "org.mariadb.jdbc.Driver");
                url = requireJdbcUrl();
                props.setProperty("user", nullToEmpty(config.storage.jdbc.username));
                props.setProperty("password", nullToEmpty(config.storage.jdbc.password));
                break;
            case "POSTGRESQL":
                tryLoad("io.github.codfish789.unilogin.libs.postgresql.Driver", "org.postgresql.Driver");
                url = requireJdbcUrl();
                props.setProperty("user", nullToEmpty(config.storage.jdbc.username));
                props.setProperty("password", nullToEmpty(config.storage.jdbc.password));
                break;
            default:
                throw new StorageException("unsupported storage.type");
        }
        Connection c;
        if ("H2".equals(type)) {
            try {
                c = DriverManager.getConnection(url, props);
            } catch (SQLException e) {
                if ("28000".equals(e.getSQLState())) {
                    Properties fallback = new Properties();
                    fallback.setProperty("user", "");
                    fallback.setProperty("password", "");
                    c = DriverManager.getConnection(url, fallback);
                } else {
                    throw e;
                }
            }
        } else {
            c = DriverManager.getConnection(url, props);
        }
        if ("SQLITE".equals(type)) {
            try (Statement st = c.createStatement()) {
                st.execute("PRAGMA busy_timeout = " + Math.max(1, config.storage.sqlite.busyTimeoutMs));
                st.execute("PRAGMA foreign_keys = ON");
                String sync = config.storage.sqlite.synchronous == null ? "NORMAL"
                        : config.storage.sqlite.synchronous.toUpperCase(Locale.ROOT);
                if (!sync.matches("NORMAL|FULL|EXTRA")) {
                    sync = "NORMAL";
                }
                this.sqliteSynchronous = sync;
                st.execute("PRAGMA synchronous = " + sync);
                st.execute("PRAGMA wal_autocheckpoint = " + Math.max(1, config.storage.sqlite.walAutocheckpointPages));
                try (ResultSet rs = st.executeQuery("PRAGMA journal_mode = WAL")) {
                    String mode = rs.next() ? rs.getString(1) : "";
                    if (!"wal".equalsIgnoreCase(mode)) {
                        try {
                            c.close();
                        } catch (Exception ignored) {
                            // ignore
                        }
                        throw new StorageException("SQLite WAL journal_mode could not be enabled (got: " + mode + ")");
                    }
                }
            } catch (StorageException e) {
                throw e;
            }
        } else if ("H2".equals(type)) {
            try (Statement st = c.createStatement()) {
                st.execute("SET LOCK_TIMEOUT " + Math.max(1000, config.storage.sqlite.busyTimeoutMs));
            }
        }
        return c;
    }

    private String requireJdbcUrl() {
        String u = config.storage.jdbc.url;
        if (u == null || u.trim().isEmpty()) {
            throw new StorageException("storage.jdbc.url is empty for backend " + type);
        }
        return u.trim();
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static void tryLoad(String... names) {
        Throwable last = null;
        for (String n : names) {
            try {
                Class.forName(n);
                return;
            } catch (Throwable t) {
                last = t;
                // try next
            }
        }
        LOG.error("UniLogin JDBC driver class not available" + (last == null ? "" : " (" + last + ")"));
    }

    private Connection ensureConnection() {
        try {
            if (connection != null && !connection.isClosed()) {
                return connection;
            }
        } catch (SQLException ignored) {
            // reconnect below
        }
        long now = System.currentTimeMillis();
        if (now < nextReconnectAt) {
            throw new StorageException("storage unavailable (reconnect backoff)");
        }
        try {
            connection = connect();
            reconnectDelay = Math.max(100, config.storage.reconnect.initialDelayMs);
            nextReconnectAt = 0;
            return connection;
        } catch (Exception e) {
            connection = null;
            long max = Math.max(reconnectDelay, config.storage.reconnect.maxDelayMs);
            nextReconnectAt = now + reconnectDelay;
            reconnectDelay = Math.min(max, reconnectDelay * 2);
            LOG.error("UniLogin storage connection failed ({}); retry in {} ms", e.getClass().getSimpleName(),
                    nextReconnectAt - now);
            throw new StorageException("storage connection failed", e);
        }
    }

    private void invalidateConnection() {
        Connection c = connection;
        connection = null;
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
                // drop
            }
        }
        nextReconnectAt = 0;
    }

    @FunctionalInterface
    private interface Work<T> {
        T run() throws Exception;
    }

    private <T> CompletableFuture<T> submit(Work<T> work) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (closed.get()) {
            future.completeExceptionally(new StorageException("storage closed"));
            return future;
        }
        try {
            executor.execute(() -> {
                try {
                    ensureConnection();
                    T value = work.run();
                    future.complete(value);
                } catch (StorageException e) {
                    future.completeExceptionally(e);
                } catch (SQLException e) {
                    invalidateConnection();
                    future.completeExceptionally(new StorageException("database error: " + e.getClass().getSimpleName(),
                            e, isUnique(e)));
                } catch (Throwable e) {
                    if (e instanceof RuntimeException && e.getCause() instanceof SQLException) {
                        invalidateConnection();
                    }
                    future.completeExceptionally(new StorageException("storage failure: " + e.getClass().getSimpleName(), e,
                            e instanceof SQLException && isUnique((SQLException) e)));
                }
            });
        } catch (RejectedExecutionException e) {
            future.completeExceptionally(new StorageException("storage write queue full"));
        }
        return future;
    }

    private static boolean isUnique(SQLException e) {
        String state = e.getSQLState();
        if (state != null && (state.equals("23505") || state.equals("23000"))) {
            return true;
        }
        int code = e.getErrorCode();
        if (code == 19 || code == 1062 || code == 23505) {
            return true;
        }
        String m = e.getMessage();
        return m != null && (m.contains("UNIQUE constraint failed") || m.contains("Duplicate entry")
                || m.contains("Unique index or primary key violation") || m.contains("duplicate key value"));
    }

    public static <T> T now(CompletableFuture<T> f) {
        try {
            return f.get(15, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            if (c instanceof StorageException) {
                throw (StorageException) c;
            }
            throw new StorageException("storage failure", c);
        } catch (Exception e) {
            throw new StorageException("storage failure", e);
        }
    }

    static String ddlResourceName(String backendType) {
        String t = backendType == null ? "SQLITE" : backendType.toUpperCase(Locale.ROOT);
        switch (t) {
            case "POSTGRESQL":
                return "postgres.sql";
            case "MARIADB":
            case "MYSQL":
                return "mysql.sql";
            case "H2":
                return "h2.sql";
            case "SQLITE":
                return "sqlite.sql";
            default:
                return t.toLowerCase(Locale.ROOT) + ".sql";
        }
    }

    private static boolean tableExists(Connection c, String tableName) throws SQLException {
        DatabaseMetaData meta = c.getMetaData();
        String[] candidates = {tableName, tableName.toLowerCase(Locale.ROOT), tableName.toUpperCase(Locale.ROOT)};
        for (String cand : candidates) {
            try (ResultSet rs = meta.getTables(c.getCatalog(), null, cand, new String[]{"TABLE"})) {
                while (rs.next()) {
                    String found = rs.getString("TABLE_NAME");
                    if (found != null && found.equalsIgnoreCase(tableName)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void initSchema() throws Exception {
        Connection c = connection;
        String ddl;
        String resource = "assets/unilogin/ddl/" + ddlResourceName(type);
        try (InputStream in = Storage.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new StorageException("DDL resource missing for backend " + type + " (" + resource + ")");
            }
            ddl = new String(readAll(in), StandardCharsets.UTF_8);
        }
        if (!"unilogin_".equals(prefix)) {
            ddl = ddl.replace("unilogin_", prefix);
        }
        // Fail-closed pre-check BEFORE running CREATE TABLE IF NOT EXISTS: reject unmanaged
        // pre-existing {p}accounts tables that lack a managed {p}meta schema_version row.
        boolean accountsExisted = tableExists(c, prefix + "accounts");
        boolean metaExisted = tableExists(c, prefix + "meta");
        if (accountsExisted) {
            if (!metaExisted) {
                throw new StorageException("pre-existing " + prefix + "accounts table found without "
                        + prefix + "meta; refusing to manage unmanaged table");
            }
            String existingVersion = null;
            try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + prefix + "meta WHERE meta_key = ?")) {
                ps.setString(1, "schema_version");
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        existingVersion = rs.getString(1);
                    }
                }
            }
            if (existingVersion == null) {
                throw new StorageException("pre-existing " + prefix + "accounts table has no schema_version in "
                        + prefix + "meta; refusing to start");
            }
            if (!"1".equals(existingVersion)) {
                throw new StorageException("unsupported schema_version " + existingVersion + "; refusing to start");
            }
        }
        List<String> statements = splitSql(ddl);
        boolean oldAuto = c.getAutoCommit();
        c.setAutoCommit(false);
        try (Statement st = c.createStatement()) {
            for (String sql : statements) {
                st.execute(sql);
            }
            String version = null;
            try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + prefix + "meta WHERE meta_key = ?")) {
                ps.setString(1, "schema_version");
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        version = rs.getString(1);
                    }
                }
            }
            if (version == null) {
                long now = System.currentTimeMillis();
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix + "meta (meta_key, meta_value, updated_at) VALUES (?, ?, ?)")) {
                    upsertMeta(c, ps, "schema_version", "1", now, false);
                    upsertMeta(c, ps, "schema_updated_at", Long.toString(now), now, false);
                    upsertMeta(c, ps, "registration_gate", "0", now, false);
                }
            } else if (!"1".equals(version)) {
                c.rollback();
                throw new StorageException("unsupported schema_version " + version + "; refusing to start");
            } else {
                long now = System.currentTimeMillis();
                try (PreparedStatement check = c.prepareStatement("SELECT 1 FROM " + prefix + "meta WHERE meta_key = ?")) {
                    check.setString(1, "registration_gate");
                    try (ResultSet rs = check.executeQuery()) {
                        if (!rs.next()) {
                            try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + prefix + "meta (meta_key, meta_value, updated_at) VALUES (?, ?, ?)")) {
                                upsertMeta(c, ins, "registration_gate", "0", now, false);
                            }
                        }
                    }
                }
            }
            c.commit();
        } catch (Exception e) {
            try {
                c.rollback();
            } catch (SQLException ignored) {
                // ignore
            }
            throw e;
        } finally {
            try {
                c.setAutoCommit(oldAuto);
            } catch (SQLException ignored) {
                // ignore
            }
        }
    }

    private static void upsertMeta(Connection c, PreparedStatement ps, String key, String value, long now, boolean update)
            throws SQLException {
        ps.setString(1, key);
        ps.setString(2, value);
        ps.setLong(3, now);
        ps.executeUpdate();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static List<String> splitSql(String ddl) {
        List<String> list = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String line : ddl.split("\\r?\\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("--") || t.startsWith("```")) {
                continue;
            }
            cur.append(line).append('\n');
            if (t.endsWith(";")) {
                String s = cur.toString().trim();
                s = s.substring(0, s.length() - 1).trim();
                if (!s.isEmpty()) {
                    list.add(s);
                }
                cur.setLength(0);
            }
        }
        if (cur.toString().trim().length() > 0) {
            list.add(cur.toString().trim());
        }
        return list;
    }

    private static Account mapAccount(ResultSet rs) throws SQLException {
        return new Account(rs.getLong("id"), rs.getString("username_lower"), rs.getString("username_canonical"),
                rs.getString("uuid"), rs.getString("offline_uuid"), rs.getString("auth_source"),
                rs.getString("password_hash"), rs.getString("register_ip"), rs.getString("last_login_ip"),
                rs.getLong("register_time"), rs.getLong("last_login_time"), rs.getLong("password_updated_at"),
                rs.getInt("failed_attempts"), rs.getLong("first_fail_time"), rs.getLong("ban_until"),
                rs.getString("session_ip"), rs.getLong("session_expire_time"), rs.getLong("session_epoch"),
                rs.getLong("updated_at"));
    }

    private Optional<Account> findOne(String where, String arg) throws SQLException {
        String sql = "SELECT * FROM " + prefix + "accounts WHERE " + where + " = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, arg);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAccount(rs)) : Optional.empty();
            }
        }
    }

    public CompletableFuture<Optional<Account>> findByName(String lower) {
        return submit(() -> findOne("username_lower", lower));
    }

    public CompletableFuture<Optional<Account>> findByUuid(String uuid) {
        return submit(() -> {
            if (uuid == null) {
                return Optional.empty();
            }
            return findOne("uuid", uuid);
        });
    }

    public CompletableFuture<Optional<Account>> findById(long id) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM " + prefix + "accounts WHERE id = ?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapAccount(rs)) : Optional.empty();
                }
            }
        });
    }

    public CompletableFuture<Long> countAccountsByIp(String ip) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT COUNT(*) FROM " + prefix + "accounts WHERE register_ip = ? AND auth_source = 'OFFLINE'")) {
                ps.setString(1, ip);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getLong(1) : 0L;
                }
            }
        });
    }

    public CompletableFuture<Long> insertAccount(NewAccount n) {
        return submit(() -> {
            String sql = "INSERT INTO " + prefix + "accounts (username_lower, username_canonical, uuid, offline_uuid, auth_source,"
                    + " password_hash, register_ip, last_login_ip, register_time, last_login_time, password_updated_at,"
                    + " failed_attempts, first_fail_time, ban_until, session_ip, session_expire_time, session_epoch, updated_at)"
                    + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0, ?, ?, ?, ?)";
            try (PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, n.usernameLower);
                ps.setString(2, n.usernameCanonical);
                ps.setString(3, n.uuid);
                ps.setString(4, n.offlineUuid);
                ps.setString(5, n.authSource);
                ps.setString(6, n.passwordHash);
                ps.setString(7, n.registerIp);
                ps.setString(8, n.lastLoginIp);
                ps.setLong(9, n.registerTime);
                ps.setLong(10, n.lastLoginTime);
                ps.setLong(11, n.passwordUpdatedAt);
                ps.setString(12, n.sessionIp);
                ps.setLong(13, n.sessionExpireTime);
                ps.setLong(14, n.sessionEpoch);
                ps.setLong(15, n.registerTime);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        return keys.getLong(1);
                    }
                }
            }
            try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery("SELECT last_insert_rowid()")) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
            return 0L;
        });
    }

    /**
     * Successful authentication write (SCHEMA §5.3). Clears account failure state, updates login
     * fields, bumps session epoch, optionally signs an IP session, and optionally upgrades/rotates
     * the password hash in the same statement. Guards against actively banned accounts.
     */
    public CompletableFuture<Void> recordLoginSuccess(long id, long now, String ip, boolean issueSession,
                                                      String sessionIp, long sessionExpireAt, String newHash) {
        return submit(() -> {
            String sql = "UPDATE " + prefix + "accounts SET last_login_time = ?, last_login_ip = ?,"
                    + " failed_attempts = 0, first_fail_time = 0, ban_until = 0,"
                    + " session_ip = ?, session_expire_time = ?, session_epoch = session_epoch + 1,"
                    + " password_hash = CASE WHEN ? THEN ? ELSE password_hash END,"
                    + " password_updated_at = CASE WHEN ? THEN ? ELSE password_updated_at END,"
                    + " updated_at = ? WHERE id = ? AND ban_until <= ?";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, now);
                ps.setString(2, ip);
                if (issueSession) {
                    ps.setString(3, sessionIp);
                    ps.setLong(4, sessionExpireAt);
                } else {
                    ps.setString(3, null);
                    ps.setLong(4, 0L);
                }
                boolean upgrade = newHash != null;
                ps.setBoolean(5, upgrade);
                ps.setString(6, newHash);
                ps.setBoolean(7, upgrade);
                ps.setLong(8, now);
                ps.setLong(9, now);
                ps.setLong(10, id);
                ps.setLong(11, now);
                if (ps.executeUpdate() != 1) {
                    throw new StorageException("account row vanished or was banned during login");
                }
                return null;
            }
        });
    }

    /**
     * Atomic guarded login-success write: also requires {@code password_hash} (exact match or NULL)
     * and {@code ban_until <= now} so an in-flight password re-hash (~250ms) can never overwrite a
     * concurrent admin ban or password reset. Returns {@code true} iff exactly 1 row was updated.
     */
    public CompletableFuture<Boolean> recordLoginSuccessGuarded(long id, long now, String ip, boolean issueSession,
                                                                String sessionIp, long sessionExpireAt,
                                                                String newHash, String expectedHash) {
        return submit(() -> {
            String where = expectedHash != null
                    ? " WHERE id = ? AND password_hash = ? AND ban_until <= ?"
                    : " WHERE id = ? AND password_hash IS NULL AND ban_until <= ?";
            String sql = "UPDATE " + prefix + "accounts SET last_login_time = ?, last_login_ip = ?,"
                    + " failed_attempts = 0, first_fail_time = 0, ban_until = 0,"
                    + " session_ip = ?, session_expire_time = ?, session_epoch = session_epoch + 1,"
                    + " password_hash = CASE WHEN ? THEN ? ELSE password_hash END,"
                    + " password_updated_at = CASE WHEN ? THEN ? ELSE password_updated_at END,"
                    + " updated_at = ?" + where;
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setLong(1, now);
                ps.setString(2, ip);
                if (issueSession) {
                    ps.setString(3, sessionIp);
                    ps.setLong(4, sessionExpireAt);
                } else {
                    ps.setString(3, null);
                    ps.setLong(4, 0L);
                }
                boolean upgrade = newHash != null;
                ps.setBoolean(5, upgrade);
                ps.setString(6, newHash);
                ps.setBoolean(7, upgrade);
                ps.setLong(8, now);
                ps.setLong(9, now);
                ps.setLong(10, id);
                if (expectedHash != null) {
                    ps.setString(11, expectedHash);
                    ps.setLong(12, now);
                } else {
                    ps.setLong(11, now);
                }
                return ps.executeUpdate() == 1;
            }
        });
    }

    public static FailureUpdate nextFailure(int failed, long firstFail, long banUntil, long now,
                                            long windowMs, int threshold, long banMs) {
        if (banUntil > now) {
            return result(failed, firstFail, banUntil);
        }
        if (banUntil > 0 && banUntil <= now) {
            failed = 0;
            firstFail = 0;
            banUntil = 0;
        }
        if (failed <= 0 || firstFail == 0 || now - firstFail > windowMs) {
            failed = 1;
            firstFail = now;
        } else {
            failed = failed + 1;
        }
        if (failed >= Math.max(1, threshold)) {
            banUntil = now + banMs;
        }
        return result(failed, firstFail, banUntil);
    }

    private static FailureUpdate result(int failed, long firstFail, long banUntil) {
        FailureUpdate u = new FailureUpdate();
        u.failedAttempts = failed;
        u.firstFailTime = firstFail;
        u.banUntil = banUntil;
        return u;
    }

    /**
     * Atomically records a password failure at account and/or IP dimension (SCHEMA 搂5.4). Pass
     * {@code accountId <= 0} to skip the account dimension and {@code ip == null} to skip IP.
     */
    public CompletableFuture<FailureOutcome> recordFailure(long accountId, String ip, long now,
                                                           boolean accountEnabled, int accThreshold, int accWindowSec,
                                                           int accBanSec, boolean ipEnabled, int ipThreshold,
                                                           int ipWindowSec, int ipBanSec) {
        return submit(() -> {
            Connection c = connection;
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            FailureOutcome out = new FailureOutcome();
            try {
                if (accountId > 0 && accountEnabled) {
                    try (PreparedStatement ps = c.prepareStatement("SELECT failed_attempts, first_fail_time, ban_until FROM "
                            + prefix + "accounts WHERE id = ?" + forUpdate())) {
                        ps.setLong(1, accountId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                FailureUpdate u = nextFailure(rs.getInt(1), rs.getLong(2), rs.getLong(3), now,
                                        accWindowSec * 1000L, accThreshold, accBanSec * 1000L);
                                out.accountFailed = u.failedAttempts;
                                out.accountBanUntil = u.banUntil;
                                out.accountBanned = u.banUntil > now;
                                try (PreparedStatement up = c.prepareStatement("UPDATE " + prefix + "accounts SET failed_attempts = ?,"
                                        + " first_fail_time = ?, ban_until = ?, updated_at = ? WHERE id = ?")) {
                                    up.setInt(1, u.failedAttempts);
                                    up.setLong(2, u.firstFailTime);
                                    up.setLong(3, u.banUntil);
                                    up.setLong(4, now);
                                    up.setLong(5, accountId);
                                    up.executeUpdate();
                                }
                            }
                        }
                    }
                }
                if (ip != null && ipEnabled) {
                    int failed = 0;
                    long first = 0;
                    long ban = 0;
                    boolean exists = false;
                    try (PreparedStatement ps = c.prepareStatement("SELECT failed_attempts, first_fail_time, ban_until FROM "
                            + prefix + "ip_bans WHERE ip_address = ?" + forUpdate())) {
                        ps.setString(1, ip);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                exists = true;
                                failed = rs.getInt(1);
                                first = rs.getLong(2);
                                ban = rs.getLong(3);
                            }
                        }
                    }
                    FailureUpdate u = nextFailure(failed, first, ban, now, ipWindowSec * 1000L, ipThreshold,
                            ipBanSec * 1000L);
                    out.ipFailed = u.failedAttempts;
                    out.ipBanUntil = u.banUntil;
                    out.ipBanned = u.banUntil > now;
                    if (exists) {
                        try (PreparedStatement up = c.prepareStatement("UPDATE " + prefix + "ip_bans SET failed_attempts = ?,"
                                + " first_fail_time = ?, ban_until = ?, updated_at = ? WHERE ip_address = ?")) {
                            up.setInt(1, u.failedAttempts);
                            up.setLong(2, u.firstFailTime);
                            up.setLong(3, u.banUntil);
                            up.setLong(4, now);
                            up.setString(5, ip);
                            up.executeUpdate();
                        }
                    } else {
                        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + prefix + "ip_bans (ip_address,"
                                + " failed_attempts, first_fail_time, ban_until, updated_at) VALUES (?, ?, ?, ?, ?)")) {
                            ins.setString(1, ip);
                            ins.setInt(2, u.failedAttempts);
                            ins.setLong(3, u.firstFailTime);
                            ins.setLong(4, u.banUntil);
                            ins.setLong(5, now);
                            ins.executeUpdate();
                        }
                    }
                }
                c.commit();
                return out;
            } catch (Exception e) {
                try {
                    c.rollback();
                } catch (SQLException ignored) {
                    // ignore
                }
                if (e instanceof SQLException) {
                    throw e;
                }
                throw e;
            } finally {
                try {
                    c.setAutoCommit(auto);
                } catch (SQLException ignored) {
                    // ignore
                }
            }
        });
    }

    String forUpdate() {
        return ("MYSQL".equals(type) || "MARIADB".equals(type) || "POSTGRESQL".equals(type))
                ? " FOR UPDATE" : "";
    }

    public CompletableFuture<Void> changePassword(long id, String newHash, long now, boolean adminReset) {
        return submit(() -> {
            String sql = "UPDATE " + prefix + "accounts SET password_hash = ?, password_updated_at = ?,"
                    + " session_ip = NULL, session_expire_time = 0, session_epoch = session_epoch + 1,"
                    + (adminReset ? " failed_attempts = 0, first_fail_time = 0, ban_until = 0," : "")
                    + " updated_at = ? WHERE id = ?";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, newHash);
                ps.setLong(2, now);
                ps.setLong(3, now);
                ps.setLong(4, id);
                if (ps.executeUpdate() != 1) {
                    throw new StorageException("account row vanished during password change");
                }
                return null;
            }
        });
    }

    public CompletableFuture<Void> logout(long id, long now) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("UPDATE " + prefix + "accounts SET session_ip = NULL,"
                    + " session_expire_time = 0, session_epoch = session_epoch + 1, updated_at = ? WHERE id = ?")) {
                ps.setLong(1, now);
                ps.setLong(2, id);
                ps.executeUpdate();
                return null;
            }
        });
    }

    public CompletableFuture<Integer> unbanAccount(String lower, long now) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("UPDATE " + prefix + "accounts SET failed_attempts = 0,"
                    + " first_fail_time = 0, ban_until = 0, updated_at = ? WHERE username_lower = ?")) {
                ps.setLong(1, now);
                ps.setString(2, lower);
                return ps.executeUpdate();
            }
        });
    }

    public CompletableFuture<Integer> unbanIp(String ip) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM " + prefix + "ip_bans WHERE ip_address = ?")) {
                ps.setString(1, ip);
                return ps.executeUpdate();
            }
        });
    }

    public CompletableFuture<Integer> deleteAccount(long id) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM " + prefix + "accounts WHERE id = ?")) {
                ps.setLong(1, id);
                return ps.executeUpdate();
            }
        });
    }

    public CompletableFuture<long[]> purge(long cutoff, long now) {
        return purge(cutoff, now, Collections.<String>emptySet(), Collections.<String>emptySet());
    }

    /**
     * Purges inactive accounts and stale/orphaned {@code pending_restore} rows in batches of 500.
     * Excludes currently online players and actively temp-banned accounts ({@code ban_until > now}),
     * and cleans linked/orphan {@code pending_restore} rows even when 0 accounts match.
     */
    public CompletableFuture<long[]> purge(long cutoff, long now, Set<String> onlineUsernamesLower,
                                           Set<String> onlinePlayerKeys) {
        final Set<String> onlineUsers = onlineUsernamesLower == null
                ? Collections.<String>emptySet() : new HashSet<>(onlineUsernamesLower);
        final Set<String> onlineKeys = onlinePlayerKeys == null
                ? Collections.<String>emptySet() : new HashSet<>(onlinePlayerKeys);
        return submit(() -> {
            Connection c = connection;
            boolean auto = c.getAutoCommit();
            final int batchLimit = 500;
            long totalAccounts = 0;
            long totalRestores = 0;
            long lastId = 0L;
            try {
                // 1. Batched account deletion (cursor on id > lastId, LIMIT 500 per batch).
                while (true) {
                    List<Long> ids = new ArrayList<>();
                    long maxSeenId = lastId;
                    int scanned = 0;
                    String selectSql = "SELECT id, username_lower FROM " + prefix + "accounts WHERE id > ? AND"
                            + " ((last_login_time > 0 AND last_login_time < ?) OR (last_login_time = 0 AND register_time < ?))"
                            + " AND (ban_until IS NULL OR ban_until <= ?) ORDER BY id ASC LIMIT " + batchLimit;
                    try (PreparedStatement ps = c.prepareStatement(selectSql)) {
                        ps.setLong(1, lastId);
                        ps.setLong(2, cutoff);
                        ps.setLong(3, cutoff);
                        ps.setLong(4, now);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                scanned++;
                                long id = rs.getLong(1);
                                String uname = rs.getString(2);
                                if (id > maxSeenId) {
                                    maxSeenId = id;
                                }
                                if (uname == null || !onlineUsers.contains(uname.toLowerCase(Locale.ROOT))) {
                                    ids.add(id);
                                }
                            }
                        }
                    }
                    if (scanned == 0) {
                        break;
                    }
                    lastId = maxSeenId;
                    if (!ids.isEmpty()) {
                        c.setAutoCommit(false);
                        try {
                            String placeholders = placeholders(ids.size());
                            try (PreparedStatement pr = c.prepareStatement(
                                    "DELETE FROM " + prefix + "pending_restore WHERE account_id IN (" + placeholders + ")")) {
                                for (int i = 0; i < ids.size(); i++) {
                                    pr.setLong(i + 1, ids.get(i));
                                }
                                totalRestores += pr.executeUpdate();
                            }
                            try (PreparedStatement pa = c.prepareStatement(
                                    "DELETE FROM " + prefix + "accounts WHERE id IN (" + placeholders + ")")) {
                                for (int i = 0; i < ids.size(); i++) {
                                    pa.setLong(i + 1, ids.get(i));
                                }
                                totalAccounts += pa.executeUpdate();
                            }
                            c.commit();
                        } catch (Exception e) {
                            try {
                                c.rollback();
                            } catch (SQLException ignored) {
                                // ignore
                            }
                            throw e;
                        } finally {
                            try {
                                c.setAutoCommit(auto);
                            } catch (SQLException ignored) {
                                // ignore
                            }
                        }
                    }
                    if (scanned < batchLimit) {
                        break;
                    }
                }
                // 2. Always clean stale or orphaned pending_restore rows in batches of 500, even if 0 accounts matched.
                String lastKey = "";
                while (true) {
                    List<String> keys = new ArrayList<>();
                    String maxSeenKey = lastKey;
                    int scanned = 0;
                    String restoreSql = "SELECT player_key FROM " + prefix + "pending_restore WHERE player_key > ? AND"
                            + " (updated_at < ? OR (account_id IS NOT NULL AND NOT EXISTS"
                            + " (SELECT 1 FROM " + prefix + "accounts a WHERE a.id = " + prefix + "pending_restore.account_id)))"
                            + " ORDER BY player_key ASC LIMIT " + batchLimit;
                    try (PreparedStatement ps = c.prepareStatement(restoreSql)) {
                        ps.setString(1, lastKey);
                        ps.setLong(2, cutoff);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                scanned++;
                                String k = rs.getString(1);
                                if (k != null) {
                                    maxSeenKey = k;
                                    if (!onlineKeys.contains(k)) {
                                        keys.add(k);
                                    }
                                }
                            }
                        }
                    }
                    if (scanned == 0) {
                        break;
                    }
                    lastKey = maxSeenKey;
                    if (!keys.isEmpty()) {
                        c.setAutoCommit(false);
                        try {
                            String placeholders = placeholders(keys.size());
                            try (PreparedStatement pr = c.prepareStatement(
                                    "DELETE FROM " + prefix + "pending_restore WHERE player_key IN (" + placeholders + ")")) {
                                for (int i = 0; i < keys.size(); i++) {
                                    pr.setString(i + 1, keys.get(i));
                                }
                                totalRestores += pr.executeUpdate();
                            }
                            c.commit();
                        } catch (Exception e) {
                            try {
                                c.rollback();
                            } catch (SQLException ignored) {
                                // ignore
                            }
                            throw e;
                        } finally {
                            try {
                                c.setAutoCommit(auto);
                            } catch (SQLException ignored) {
                                // ignore
                            }
                        }
                    }
                    if (scanned < batchLimit) {
                        break;
                    }
                }
                return new long[]{totalAccounts, totalRestores};
            } finally {
                try {
                    c.setAutoCommit(auto);
                } catch (SQLException ignored) {
                    // ignore
                }
            }
        });
    }

    private static String placeholders(int count) {
        StringBuilder sb = new StringBuilder(count * 2);
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('?');
        }
        return sb.toString();
    }

    public CompletableFuture<Void> bindUuid(long id, String uuid, String newSource, String newLower,
                                            String newCanonical, String newOfflineUuid, long now) {
        return submit(() -> {
            String sql = "UPDATE " + prefix + "accounts SET uuid = ?, auth_source = ?,"
                    + " username_lower = COALESCE(?, username_lower),"
                    + " username_canonical = COALESCE(?, username_canonical),"
                    + " offline_uuid = COALESCE(?, offline_uuid),"
                    + " session_ip = NULL, session_expire_time = 0, session_epoch = session_epoch + 1,"
                    + " updated_at = ? WHERE id = ?";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, uuid);
                ps.setString(2, newSource);
                ps.setString(3, newLower);
                ps.setString(4, newCanonical);
                ps.setString(5, newOfflineUuid);
                ps.setLong(6, now);
                ps.setLong(7, id);
                if (ps.executeUpdate() != 1) {
                    throw new StorageException("account row vanished during binding");
                }
                return null;
            }
        });
    }

    public CompletableFuture<Boolean> setFirstPassword(long id, String newHash, long now) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("UPDATE " + prefix + "accounts SET password_hash = ?,"
                    + " password_updated_at = ?, updated_at = ? WHERE id = ? AND password_hash IS NULL")) {
                ps.setString(1, newHash);
                ps.setLong(2, now);
                ps.setLong(3, now);
                ps.setLong(4, id);
                return ps.executeUpdate() == 1;
            }
        });
    }

    public CompletableFuture<Void> upsertPendingRestore(PendingRestore r) {
        return submit(() -> {
            boolean elevateSync = "SQLITE".equals(type)
                    && !"FULL".equals(sqliteSynchronous) && !"EXTRA".equals(sqliteSynchronous);
            if (elevateSync) {
                try (Statement st = connection.createStatement()) {
                    st.execute("PRAGMA synchronous = FULL");
                }
            }
            try {
                try (PreparedStatement check = connection.prepareStatement("SELECT 1 FROM " + prefix + "pending_restore WHERE player_key = ?")) {
                    check.setString(1, r.playerKey);
                    try (ResultSet rs = check.executeQuery()) {
                        if (rs.next()) {
                            // Existing snapshot must never be overwritten by a possibly emptied state.
                            return null;
                        }
                    }
                }
                String sql = "INSERT INTO " + prefix + "pending_restore (player_key, account_id, dimension, pos_x, pos_y, pos_z,"
                        + " yaw, pitch, inventory_backup, backup_format, backup_sha256, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
                try (PreparedStatement ps = connection.prepareStatement(sql)) {
                    ps.setString(1, r.playerKey);
                    if (r.accountId == null) {
                        ps.setNull(2, java.sql.Types.BIGINT);
                    } else {
                        ps.setLong(2, r.accountId);
                    }
                    ps.setString(3, r.dimension);
                    ps.setDouble(4, r.posX);
                    ps.setDouble(5, r.posY);
                    ps.setDouble(6, r.posZ);
                    ps.setFloat(7, r.yaw);
                    ps.setFloat(8, r.pitch);
                    if (r.inventoryBackup == null) {
                        ps.setNull(9, java.sql.Types.BLOB);
                        ps.setString(10, null);
                        ps.setString(11, null);
                    } else {
                        ps.setBytes(9, r.inventoryBackup);
                        ps.setString(10, r.backupFormat);
                        ps.setString(11, r.backupSha256);
                    }
                    ps.setLong(12, r.createdAt);
                    ps.setLong(13, r.updatedAt);
                    ps.executeUpdate();
                }
                return null;
            } finally {
                if (elevateSync) {
                    try (Statement st = connection.createStatement()) {
                        st.execute("PRAGMA synchronous = " + sqliteSynchronous);
                    } catch (SQLException ignored) {
                        // best-effort restore of previous synchronous level
                    }
                }
            }
        });
    }

    public CompletableFuture<Optional<PendingRestore>> findPendingRestore(String playerKey) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT * FROM " + prefix + "pending_restore WHERE player_key = ?")) {
                ps.setString(1, playerKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    long accountId = rs.getLong("account_id");
                    Long aid = rs.wasNull() ? null : accountId;
                    return Optional.of(new PendingRestore(rs.getString("player_key"), aid, rs.getString("dimension"),
                            rs.getDouble("pos_x"), rs.getDouble("pos_y"), rs.getDouble("pos_z"), rs.getFloat("yaw"),
                            rs.getFloat("pitch"), rs.getBytes("inventory_backup"), rs.getString("backup_format"),
                            rs.getString("backup_sha256"), rs.getLong("created_at"), rs.getLong("updated_at")));
                }
            }
        });
    }

    public CompletableFuture<Void> updatePendingRestoreAccount(String playerKey, long accountId, long now) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("UPDATE " + prefix + "pending_restore SET account_id = ?,"
                    + " updated_at = ? WHERE player_key = ?")) {
                ps.setLong(1, accountId);
                ps.setLong(2, now);
                ps.setString(3, playerKey);
                ps.executeUpdate();
                return null;
            }
        });
    }

    public CompletableFuture<Void> deletePendingRestore(String playerKey) {
        return submit(() -> {
            try (PreparedStatement ps = connection.prepareStatement("DELETE FROM " + prefix + "pending_restore WHERE player_key = ?")) {
                ps.setString(1, playerKey);
                ps.executeUpdate();
                return null;
            }
        });
    }

    /** Drains queued work, checkpoints WAL (SQLite) and closes the connection. */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.shutdown();
            int timeout = Math.max(1000, config.storage.shutdownDrainTimeoutMs);
            if (!executor.awaitTermination(timeout, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Connection c = connection;
        connection = null;
        if (c != null) {
            try {
                if ("SQLITE".equals(type)) {
                    try (Statement st = c.createStatement()) {
                        st.execute("PRAGMA wal_checkpoint(TRUNCATE)");
                    }
                }
            } catch (Exception e) {
                LOG.warn("UniLogin storage checkpoint failed: {}", e.getClass().getSimpleName());
            }
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }
}
