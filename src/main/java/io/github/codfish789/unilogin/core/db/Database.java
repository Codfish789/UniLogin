package io.github.codfish789.unilogin.core.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.protocol.ResultCode;

import java.io.File;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Database layer for SCHEMA.md v1: SQLite (default, WAL + dedicated write connection + bounded
 * write queue), H2 embedded, and MySQL/MariaDB/PostgreSQL via HikariCP. Every write runs on the
 * single {@code UniLogin-Write} thread through {@link #write(Callable)}; reads use a small pool.
 * All account state changes are short transactions that re-check under {@code FOR UPDATE} (or the
 * SQLite write lock) before committing. Any failure maps to a Fail-Closed {@link StorageException}.
 */
public final class Database implements AutoCloseable {
    private final UniLoginConfig.Storage cfg;
    private final Consumer<String> warn;
    private final Consumer<String> error;
    private final boolean sqlite;
    private final boolean h2;
    private final boolean embedded;
    private final String prefix;

    private volatile boolean ready;
    private volatile boolean acceptingWrites = true;
    private volatile String fatalReason;

    private Connection writeConn;
    private final ThreadLocal<Connection> remoteWrite = new ThreadLocal<>();
    private HikariDataSource hikari;
    private final BlockingQueue<Connection> readPool = new ArrayBlockingQueue<>(32);
    private final List<Connection> readPoolAll = new ArrayList<>();
    private int readPoolSize;

    private final BlockingQueue<FutureTask<?>> writeQueue;
    private Thread writeThread;
    private final AtomicInteger pendingWrites = new AtomicInteger();
    private final Object drainMonitor = new Object();
    private volatile boolean stopWriteThread;
    private final int queueCapacity;
    private final long offerTimeoutMs;

    public Database(UniLoginConfig.Storage cfg, Consumer<String> warn, Consumer<String> error) {
        this.cfg = cfg;
        this.warn = warn == null ? s -> { } : warn;
        this.error = error == null ? s -> { } : error;
        this.sqlite = "SQLITE".equals(cfg.type);
        this.h2 = "H2".equals(cfg.type);
        this.embedded = sqlite || h2;
        if (!cfg.tablePrefix.matches("^[a-z][a-z0-9_]{0,15}$")) {
            throw new IllegalArgumentException("invalid table prefix");
        }
        this.prefix = cfg.tablePrefix;
        this.queueCapacity = Math.max(1, cfg.writeQueueCapacity);
        this.offerTimeoutMs = Math.max(1, cfg.writeQueueOfferTimeoutMs);
        this.writeQueue = new ArrayBlockingQueue<>(queueCapacity);
    }

    // ------------------------------------------------------------------ records

    public enum AccountStatus {
        OK, NOT_FOUND, HASH_CHANGED, SOURCE_CHANGED, BANNED, IDENTITY_CONFLICT, UUID_IN_USE, UUID_ALREADY_BOUND, IP_LIMIT
    }

    public static final class AccountRecord {
        public final long id;
        public final String usernameLower;
        public final String usernameCanonical;
        public final String uuid;
        public final String offlineUuid;
        public final String authSource;
        public final String passwordHash;
        public final String registerIp;
        public final String lastLoginIp;
        public final long registerTime;
        public final long lastLoginTime;
        public final long passwordUpdatedAt;
        public final int failedAttempts;
        public final long firstFailTime;
        public final long banUntil;
        public final String sessionIp;
        public final long sessionExpireTime;
        public final long sessionEpoch;
        public final long updatedAt;

        AccountRecord(long id, String usernameLower, String usernameCanonical, String uuid, String offlineUuid,
                      String authSource, String passwordHash, String registerIp, String lastLoginIp, long registerTime,
                      long lastLoginTime, long passwordUpdatedAt, int failedAttempts, long firstFailTime, long banUntil,
                      String sessionIp, long sessionExpireTime, long sessionEpoch, long updatedAt) {
            this.id = id;
            this.usernameLower = usernameLower;
            this.usernameCanonical = usernameCanonical;
            this.uuid = uuid;
            this.offlineUuid = offlineUuid;
            this.authSource = authSource;
            this.passwordHash = passwordHash;
            this.registerIp = registerIp;
            this.lastLoginIp = lastLoginIp;
            this.registerTime = registerTime;
            this.lastLoginTime = lastLoginTime;
            this.passwordUpdatedAt = passwordUpdatedAt;
            this.failedAttempts = failedAttempts;
            this.firstFailTime = firstFailTime;
            this.banUntil = banUntil;
            this.sessionIp = sessionIp;
            this.sessionExpireTime = sessionExpireTime;
            this.sessionEpoch = sessionEpoch;
            this.updatedAt = updatedAt;
        }

        public boolean hasPassword() {
            return passwordHash != null;
        }

        @Override
        public String toString() {
            // Never expose the password hash.
            return "AccountRecord{id=" + id + ", username=" + usernameCanonical + ", source=" + authSource + "}";
        }
    }

    public static final class PendingRestore {
        public final String playerKey;
        public final Long accountId;
        public final String dimension;
        public final double posX;
        public final double posY;
        public final double posZ;
        public final float yaw;
        public final float pitch;
        public final byte[] inventoryBackup;
        public final String backupFormat;
        public final String backupSha256;
        public final long createdAt;
        public final long updatedAt;

        public PendingRestore(String playerKey, Long accountId, String dimension, double posX, double posY, double posZ,
                              float yaw, float pitch, byte[] inventoryBackup, String backupFormat, String backupSha256,
                              long createdAt, long updatedAt) {
            this.playerKey = playerKey;
            this.accountId = accountId;
            this.dimension = dimension;
            this.posX = posX;
            this.posY = posY;
            this.posZ = posZ;
            this.yaw = yaw;
            this.pitch = pitch;
            this.inventoryBackup = inventoryBackup;
            this.backupFormat = backupFormat;
            this.backupSha256 = backupSha256;
            this.createdAt = createdAt;
            this.updatedAt = updatedAt;
        }
    }

    /** Storage failure mapped to Fail-Closed behaviour; code is ERR_STORAGE_UNAVAILABLE or ERR_SHUTTING_DOWN. */
    public static final class StorageException extends Exception {
        private final int code;

        public StorageException(int code, String message) {
            super(message);
            this.code = code;
        }

        public StorageException(int code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        public ResultCode code() {
            return ResultCode.fromCode(code);
        }
    }

    // ------------------------------------------------------------------ lifecycle

    public synchronized void init() throws StorageException {
        if (ready) {
            return;
        }
        try {
            if (sqlite) {
                initSqlite();
            } else if (h2) {
                initH2();
            } else {
                initRemote();
            }
            startWriteThread();
            // Schema verification runs on the write thread via write(); mark temporarily ready.
            ready = true;
            ensureSchema();
            if (fatalReason != null) {
                throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), fatalReason);
            }
        } catch (StorageException e) {
            ready = false;
            fatalReason = e.getMessage();
            stopWriteThread = true;
            closeQuietly();
            throw e;
        } catch (Exception e) {
            ready = false;
            fatalReason = "storage init failed: " + e.getClass().getSimpleName();
            stopWriteThread = true;
            closeQuietly();
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "storage init failed: " + safeMessage(e), e);
        }
    }

    public boolean isReady() {
        return ready;
    }

    /** Test/diagnostic helper: JDBC URL for the configured embedded SQLite file (null for other backends). */
    public String testJdbcUrl() {
        return sqlite ? "jdbc:sqlite:" + Paths.get(cfg.sqliteFile).toAbsolutePath().normalize() : null;
    }

    public String fatalReason() {
        return fatalReason;
    }

    /** Marks storage unusable (e.g. after an unexpected connection failure) until restart. */
    public void markUnavailable(String reason) {
        ready = false;
        fatalReason = reason;
        error.accept("storage marked unavailable: " + reason);
    }

    private void initSqlite() throws Exception {
        Path file = Paths.get(cfg.sqliteFile).toAbsolutePath().normalize();
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        String url = "jdbc:sqlite:" + file;
        // Explicit driver registration: DriverManager's automatic ServiceLoader lookup does not
        // reliably see JDBC drivers under Fabric's Knot class loader.
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(),
                    "SQLite JDBC driver (org.sqlite.JDBC) is not present in the mod jar", e);
        }
        writeConn = DriverManager.getConnection(url);
        try (Statement st = writeConn.createStatement()) {
            st.execute("PRAGMA busy_timeout = " + cfg.sqliteBusyTimeoutMs);
            st.execute("PRAGMA foreign_keys = ON");
            String mode = null;
            try (ResultSet rs = st.executeQuery("PRAGMA journal_mode = WAL")) {
                if (rs.next()) {
                    mode = rs.getString(1);
                }
            }
            if (!"wal".equalsIgnoreCase(mode)) {
                throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(),
                        "SQLite WAL mode could not be enabled (got " + mode + "); refusing to run non-WAL");
            }
            st.execute("PRAGMA synchronous = " + cfg.sqliteSynchronous);
            st.execute("PRAGMA wal_autocheckpoint = " + cfg.sqliteWalAutocheckpointPages);
        }
        readPoolSize = Math.max(1, cfg.poolMaximumPoolSize);
        for (int i = 0; i < readPoolSize; i++) {
            Connection rc = DriverManager.getConnection(url);
            try (Statement st = rc.createStatement()) {
                st.execute("PRAGMA busy_timeout = " + cfg.sqliteBusyTimeoutMs);
                st.execute("PRAGMA query_only = ON");
            }
            readPool.offer(rc);
            readPoolAll.add(rc);
        }
    }

    private static final String SHADED_LIBS_PREFIX = "io.github.codfish789.unilogin.libs.";

    /**
     * Loads a shaded JDBC driver by trying its relocated package name first (inside the Universal
     * Jar) and falling back to its original package name (unshaded unit tests / dev runtime).
     * {@code org.sqlite.JDBC} is intentionally un-relocated for JNI {@code NativeDB}.
     */
    static String loadShadedDriver(String originalClassName) throws ClassNotFoundException {
        String relocated = originalClassName.startsWith(SHADED_LIBS_PREFIX)
                ? originalClassName
                : SHADED_LIBS_PREFIX + originalClassName;
        try {
            Class.forName(relocated);
            return relocated;
        } catch (ClassNotFoundException ignored) {
            Class.forName(originalClassName);
            return originalClassName;
        }
    }

    private void initH2() throws Exception {
        Path file = Paths.get(cfg.h2File).toAbsolutePath().normalize();
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        loadShadedDriver("org.h2.Driver");
        String url = "jdbc:h2:file:" + file.toString().replace('\\', '/');
        String h2User = "sa";
        try {
            writeConn = DriverManager.getConnection(url, h2User, "");
        } catch (SQLException e) {
            if ("28000".equals(e.getSQLState())) {
                h2User = "";
                writeConn = DriverManager.getConnection(url, h2User, "");
            } else {
                throw e;
            }
        }
        try (Statement st = writeConn.createStatement()) {
            st.execute("SET WRITE_DELAY 0");
        }
        readPoolSize = Math.max(1, cfg.poolMaximumPoolSize);
        for (int i = 0; i < readPoolSize; i++) {
            Connection rc = DriverManager.getConnection(url, h2User, "");
            readPool.offer(rc);
            readPoolAll.add(rc);
        }
    }

    private void initRemote() throws Exception {
        if (cfg.jdbcUrl == null || cfg.jdbcUrl.isEmpty() || cfg.jdbcUsername == null || cfg.jdbcUsername.isEmpty()) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(),
                    "remote storage requires storage.jdbc.url and storage.jdbc.username");
        }
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(cfg.jdbcUrl);
        hc.setUsername(cfg.jdbcUsername);
        hc.setPassword(cfg.jdbcPassword == null ? "" : cfg.jdbcPassword);
        switch (cfg.type) {
            case "MYSQL":
                hc.setDriverClassName(loadShadedDriver("com.mysql.cj.jdbc.Driver"));
                break;
            case "MARIADB":
                hc.setDriverClassName(loadShadedDriver("org.mariadb.jdbc.Driver"));
                break;
            case "POSTGRESQL":
                hc.setDriverClassName(loadShadedDriver("org.postgresql.Driver"));
                break;
            default:
                throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "unknown storage type");
        }
        hc.setMaximumPoolSize(cfg.poolMaximumPoolSize);
        hc.setMinimumIdle(Math.min(cfg.poolMinimumIdle, cfg.poolMaximumPoolSize));
        hc.setConnectionTimeout(cfg.poolConnectionTimeoutMs);
        hc.setIdleTimeout(cfg.poolIdleTimeoutMs);
        hc.setMaxLifetime(cfg.poolMaxLifetimeMs);
        if (cfg.poolKeepaliveMs >= 30000) {
            hc.setKeepaliveTime(cfg.poolKeepaliveMs);
        }
        hc.setPoolName("UniLogin-DB");
        hc.setInitializationFailTimeout(cfg.poolConnectionTimeoutMs);
        hikari = new HikariDataSource(hc);
    }

    private void startWriteThread() {
        writeThread = new Thread(this::writeLoop, "UniLogin-Write");
        writeThread.setDaemon(true);
        writeThread.start();
    }

    private void writeLoop() {
        while (true) {
            FutureTask<?> task;
            try {
                task = writeQueue.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (task == null) {
                if (stopWriteThread && writeQueue.isEmpty()) {
                    break;
                }
                continue;
            }
            try {
                if (!embedded) {
                    Connection c = hikari.getConnection();
                    remoteWrite.set(c);
                    try {
                        task.run();
                    } finally {
                        remoteWrite.remove();
                        try {
                            c.setAutoCommit(true);
                        } catch (SQLException ignored) {
                            // closing anyway
                        }
                        c.close();
                    }
                } else {
                    task.run();
                }
            } catch (Throwable t) {
                // FutureTask captures task exceptions; this only guards infrastructure failures.
                error.accept("write worker infrastructure error: " + t.getClass().getSimpleName());
            } finally {
                if (pendingWrites.decrementAndGet() <= 0) {
                    synchronized (drainMonitor) {
                        drainMonitor.notifyAll();
                    }
                }
            }
        }
    }

    /** Executes a write task on the single write thread and waits for its result. */
    public <T> T write(Callable<T> task) throws StorageException {
        if (!ready) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "storage not ready");
        }
        if (!acceptingWrites) {
            throw new StorageException(ResultCode.ERR_SHUTTING_DOWN.code(), "storage is shutting down");
        }
        return enqueue(task);
    }

    private <T> T internalWrite(Callable<T> task) throws StorageException {
        if (!ready) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "storage not ready");
        }
        return enqueue(task);
    }

    private <T> T enqueue(Callable<T> task) throws StorageException {
        FutureTask<T> ft = new FutureTask<>(task);
        pendingWrites.incrementAndGet();
        boolean offered;
        try {
            offered = writeQueue.offer(ft, offerTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pendingWrites.decrementAndGet();
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "interrupted while queuing write");
        }
        if (!offered) {
            pendingWrites.decrementAndGet();
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "write queue saturated");
        }
        try {
            return ft.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "interrupted while waiting for write");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof StorageException se) {
                throw se;
            }
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(),
                    "write failed: " + (cause == null ? "unknown" : cause.getClass().getSimpleName()), cause);
        }
    }

    /** Simple read helper; must not be called on the write thread or server main thread. */
    private <T> T read(SqlFn<T> fn) throws StorageException {
        if (!ready) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "storage not ready");
        }
        Connection c = null;
        boolean pooled = false;
        try {
            if (embedded) {
                c = readPool.poll(1, TimeUnit.SECONDS);
                if (c == null) {
                    throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "read pool exhausted");
                }
                pooled = true;
            } else {
                c = hikari.getConnection();
            }
            return fn.apply(c);
        } catch (StorageException e) {
            throw e;
        } catch (SQLException e) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "read failed: " + safeMessage(e), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "interrupted");
        } finally {
            if (c != null) {
                if (pooled) {
                    readPool.offer(c);
                } else {
                    try {
                        c.close();
                    } catch (SQLException ignored) {
                        // pool will discard broken connections
                    }
                }
            }
        }
    }

    private Connection wc() {
        return embedded ? writeConn : remoteWrite.get();
    }

    private <T> T tx(SqlWork<T> work) throws SQLException {
        Connection c = wc();
        if (sqlite) {
            try (Statement st = c.createStatement()) {
                st.execute("BEGIN IMMEDIATE");
            }
            boolean ok = false;
            try {
                T result = work.run(c);
                try (Statement st = c.createStatement()) {
                    st.execute("COMMIT");
                }
                ok = true;
                return result;
            } finally {
                if (!ok) {
                    try (Statement st = c.createStatement()) {
                        st.execute("ROLLBACK");
                    } catch (SQLException ignored) {
                        // transaction may already be rolled back by SQLite
                    }
                }
            }
        }
        c.setAutoCommit(false);
        try {
            T result = work.run(c);
            c.commit();
            return result;
        } catch (SQLException | RuntimeException e) {
            try {
                c.rollback();
            } catch (SQLException ignored) {
                // ignore
            }
            throw e;
        } finally {
            try {
                c.setAutoCommit(true);
            } catch (SQLException ignored) {
                // ignore
            }
        }
    }

    private interface SqlFn<T> {
        T apply(Connection c) throws SQLException;
    }

    private interface SqlWork<T> {
        T run(Connection c) throws SQLException;
    }

    // ------------------------------------------------------------------ schema

    private String t(String name) {
        return prefix + name;
    }

    private static final String SQLITE_SCHEMA = ""
            + "CREATE TABLE IF NOT EXISTS {p}meta ( meta_key VARCHAR(64) NOT NULL, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (meta_key) );\n"
            + "CREATE TABLE IF NOT EXISTS {p}accounts ( id INTEGER PRIMARY KEY AUTOINCREMENT, username_lower VARCHAR(32) NOT NULL COLLATE BINARY, username_canonical VARCHAR(32) NOT NULL, uuid VARCHAR(36) NULL COLLATE BINARY, offline_uuid VARCHAR(36) NULL COLLATE BINARY, auth_source VARCHAR(16) NOT NULL, password_hash VARCHAR(100) NULL, register_ip VARCHAR(45) NOT NULL COLLATE BINARY, last_login_ip VARCHAR(45) NULL COLLATE BINARY, register_time BIGINT NOT NULL, last_login_time BIGINT NOT NULL DEFAULT 0, password_updated_at BIGINT NOT NULL DEFAULT 0, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, session_ip VARCHAR(45) NULL COLLATE BINARY, session_expire_time BIGINT NOT NULL DEFAULT 0, session_epoch BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, CONSTRAINT ck_{p}accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT ck_{p}accounts_source CHECK ( (auth_source = 'OFFLINE' AND uuid IS NULL AND password_hash IS NOT NULL) OR (auth_source = 'UNKNOWN' AND uuid IS NOT NULL AND password_hash IS NOT NULL) OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL) ) );\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_username_lower ON {p}accounts (username_lower);\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_uuid ON {p}accounts (uuid);\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_offline_uuid ON {p}accounts (offline_uuid);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}accounts_register_ip ON {p}accounts (register_ip);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}accounts_ban_until ON {p}accounts (ban_until);\n"
            + "CREATE TABLE IF NOT EXISTS {p}ip_bans ( ip_address VARCHAR(45) NOT NULL COLLATE BINARY, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, PRIMARY KEY (ip_address) );\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}ip_bans_ban_until ON {p}ip_bans (ban_until);\n"
            + "CREATE TABLE IF NOT EXISTS {p}pending_restore ( player_key VARCHAR(64) NOT NULL COLLATE BINARY, account_id BIGINT NULL, dimension VARCHAR(128) NOT NULL, pos_x DOUBLE NOT NULL, pos_y DOUBLE NOT NULL, pos_z DOUBLE NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, inventory_backup BLOB NULL, backup_format VARCHAR(32) NULL, backup_sha256 VARCHAR(64) NULL COLLATE BINARY, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY (player_key), CONSTRAINT ck_{p}pending_restore_backup CHECK ( (inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL) OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL) ) );\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_account ON {p}pending_restore (account_id);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_updated_at ON {p}pending_restore (updated_at);";

    private static final String MYSQL_SCHEMA = ""
            + "CREATE TABLE IF NOT EXISTS `{p}meta` (`meta_key` VARCHAR(64) NOT NULL, `meta_value` VARCHAR(255) NOT NULL, `updated_at` BIGINT NOT NULL, PRIMARY KEY (`meta_key`)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;\n"
            + "CREATE TABLE IF NOT EXISTS `{p}accounts` (`id` BIGINT NOT NULL AUTO_INCREMENT, `username_lower` VARCHAR(32) NOT NULL, `username_canonical` VARCHAR(32) NOT NULL, `uuid` VARCHAR(36) NULL, `offline_uuid` VARCHAR(36) NULL, `auth_source` VARCHAR(16) NOT NULL, `password_hash` VARCHAR(100) NULL, `register_ip` VARCHAR(45) NOT NULL, `last_login_ip` VARCHAR(45) NULL, `register_time` BIGINT NOT NULL, `last_login_time` BIGINT NOT NULL DEFAULT 0, `password_updated_at` BIGINT NOT NULL DEFAULT 0, `failed_attempts` INT NOT NULL DEFAULT 0, `first_fail_time` BIGINT NOT NULL DEFAULT 0, `ban_until` BIGINT NOT NULL DEFAULT 0, `session_ip` VARCHAR(45) NULL, `session_expire_time` BIGINT NOT NULL DEFAULT 0, `session_epoch` BIGINT NOT NULL DEFAULT 0, `updated_at` BIGINT NOT NULL, PRIMARY KEY (`id`), UNIQUE KEY `uq_{p}accounts_username_lower` (`username_lower`), UNIQUE KEY `uq_{p}accounts_uuid` (`uuid`), UNIQUE KEY `uq_{p}accounts_offline_uuid` (`offline_uuid`), KEY `idx_{p}accounts_register_ip` (`register_ip`), KEY `idx_{p}accounts_ban_until` (`ban_until`), CONSTRAINT `ck_{p}accounts_auth_source` CHECK (`auth_source` IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT `ck_{p}accounts_source` CHECK ((`auth_source` = 'OFFLINE' AND `uuid` IS NULL AND `password_hash` IS NOT NULL) OR (`auth_source` = 'UNKNOWN' AND `uuid` IS NOT NULL AND `password_hash` IS NOT NULL) OR (`auth_source` = 'PREMIUM_VERIFIED' AND `uuid` IS NOT NULL))) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;\n"
            + "CREATE TABLE IF NOT EXISTS `{p}ip_bans` (`ip_address` VARCHAR(45) NOT NULL, `failed_attempts` INT NOT NULL DEFAULT 0, `first_fail_time` BIGINT NOT NULL DEFAULT 0, `ban_until` BIGINT NOT NULL DEFAULT 0, `updated_at` BIGINT NOT NULL, PRIMARY KEY (`ip_address`), KEY `idx_{p}ip_bans_ban_until` (`ban_until`)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;\n"
            + "CREATE TABLE IF NOT EXISTS `{p}pending_restore` (`player_key` VARCHAR(64) NOT NULL, `account_id` BIGINT NULL, `dimension` VARCHAR(128) NOT NULL, `pos_x` DOUBLE NOT NULL, `pos_y` DOUBLE NOT NULL, `pos_z` DOUBLE NOT NULL, `yaw` FLOAT NOT NULL, `pitch` FLOAT NOT NULL, `inventory_backup` MEDIUMBLOB NULL, `backup_format` VARCHAR(32) NULL, `backup_sha256` VARCHAR(64) NULL, `created_at` BIGINT NOT NULL, `updated_at` BIGINT NOT NULL, PRIMARY KEY (`player_key`), KEY `idx_{p}pending_restore_account` (`account_id`), KEY `idx_{p}pending_restore_updated_at` (`updated_at`), CONSTRAINT `ck_{p}pending_restore_backup` CHECK ((`inventory_backup` IS NULL AND `backup_format` IS NULL AND `backup_sha256` IS NULL) OR (`inventory_backup` IS NOT NULL AND `backup_format` IS NOT NULL AND `backup_sha256` IS NOT NULL))) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin";

    private static final String PG_SCHEMA = ""
            + "CREATE TABLE IF NOT EXISTS {p}meta (meta_key VARCHAR(64) PRIMARY KEY, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL);\n"
            + "CREATE TABLE IF NOT EXISTS {p}accounts (id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, username_lower VARCHAR(32) COLLATE \"C\" NOT NULL, username_canonical VARCHAR(32) NOT NULL, uuid VARCHAR(36) COLLATE \"C\" NULL, offline_uuid VARCHAR(36) COLLATE \"C\" NULL, auth_source VARCHAR(16) NOT NULL, password_hash VARCHAR(100) NULL, register_ip VARCHAR(45) COLLATE \"C\" NOT NULL, last_login_ip VARCHAR(45) COLLATE \"C\" NULL, register_time BIGINT NOT NULL, last_login_time BIGINT NOT NULL DEFAULT 0, password_updated_at BIGINT NOT NULL DEFAULT 0, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, session_ip VARCHAR(45) COLLATE \"C\" NULL, session_expire_time BIGINT NOT NULL DEFAULT 0, session_epoch BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, CONSTRAINT ck_{p}accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT ck_{p}accounts_source CHECK ((auth_source = 'OFFLINE' AND uuid IS NULL AND password_hash IS NOT NULL) OR (auth_source = 'UNKNOWN' AND uuid IS NOT NULL AND password_hash IS NOT NULL) OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)));\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_username_lower ON {p}accounts (username_lower);\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_uuid ON {p}accounts (uuid);\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_offline_uuid ON {p}accounts (offline_uuid);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}accounts_register_ip ON {p}accounts (register_ip);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}accounts_ban_until ON {p}accounts (ban_until);\n"
            + "CREATE TABLE IF NOT EXISTS {p}ip_bans (ip_address VARCHAR(45) COLLATE \"C\" NOT NULL PRIMARY KEY, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}ip_bans_ban_until ON {p}ip_bans (ban_until);\n"
            + "CREATE TABLE IF NOT EXISTS {p}pending_restore (player_key VARCHAR(64) COLLATE \"C\" NOT NULL PRIMARY KEY, account_id BIGINT NULL, dimension VARCHAR(128) NOT NULL, pos_x DOUBLE PRECISION NOT NULL, pos_y DOUBLE PRECISION NOT NULL, pos_z DOUBLE PRECISION NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, inventory_backup BYTEA NULL, backup_format VARCHAR(32) NULL, backup_sha256 VARCHAR(64) COLLATE \"C\" NULL, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, CONSTRAINT ck_{p}pending_restore_backup CHECK ((inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL) OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)));\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_account ON {p}pending_restore (account_id);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_updated_at ON {p}pending_restore (updated_at)";

    private static final String H2_SCHEMA = ""
            + "CREATE TABLE IF NOT EXISTS {p}meta (meta_key VARCHAR(64) NOT NULL PRIMARY KEY, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL);\n"
            + "CREATE TABLE IF NOT EXISTS {p}accounts (id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, username_lower VARCHAR(32) NOT NULL, username_canonical VARCHAR(32) NOT NULL, uuid VARCHAR(36) NULL, offline_uuid VARCHAR(36) NULL, auth_source VARCHAR(16) NOT NULL, password_hash VARCHAR(100) NULL, register_ip VARCHAR(45) NOT NULL, last_login_ip VARCHAR(45) NULL, register_time BIGINT NOT NULL, last_login_time BIGINT NOT NULL DEFAULT 0, password_updated_at BIGINT NOT NULL DEFAULT 0, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, session_ip VARCHAR(45) NULL, session_expire_time BIGINT NOT NULL DEFAULT 0, session_epoch BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, CONSTRAINT ck_{p}accounts_auth_source CHECK (auth_source IN ('OFFLINE','PREMIUM_VERIFIED','UNKNOWN')), CONSTRAINT ck_{p}accounts_source CHECK ((auth_source = 'OFFLINE' AND uuid IS NULL AND password_hash IS NOT NULL) OR (auth_source = 'UNKNOWN' AND uuid IS NOT NULL AND password_hash IS NOT NULL) OR (auth_source = 'PREMIUM_VERIFIED' AND uuid IS NOT NULL)));\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_username_lower ON {p}accounts (username_lower);\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_uuid ON {p}accounts (uuid);\n"
            + "CREATE UNIQUE INDEX IF NOT EXISTS uq_{p}accounts_offline_uuid ON {p}accounts (offline_uuid);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}accounts_register_ip ON {p}accounts (register_ip);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}accounts_ban_until ON {p}accounts (ban_until);\n"
            + "CREATE TABLE IF NOT EXISTS {p}ip_bans (ip_address VARCHAR(45) NOT NULL PRIMARY KEY, failed_attempts INTEGER NOT NULL DEFAULT 0, first_fail_time BIGINT NOT NULL DEFAULT 0, ban_until BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}ip_bans_ban_until ON {p}ip_bans (ban_until);\n"
            + "CREATE TABLE IF NOT EXISTS {p}pending_restore (player_key VARCHAR(64) NOT NULL PRIMARY KEY, account_id BIGINT NULL, dimension VARCHAR(128) NOT NULL, pos_x DOUBLE NOT NULL, pos_y DOUBLE NOT NULL, pos_z DOUBLE NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, inventory_backup BLOB NULL, backup_format VARCHAR(32) NULL, backup_sha256 VARCHAR(64) NULL, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, CONSTRAINT ck_{p}pending_restore_backup CHECK ((inventory_backup IS NULL AND backup_format IS NULL AND backup_sha256 IS NULL) OR (inventory_backup IS NOT NULL AND backup_format IS NOT NULL AND backup_sha256 IS NOT NULL)));\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_account ON {p}pending_restore (account_id);\n"
            + "CREATE INDEX IF NOT EXISTS idx_{p}pending_restore_updated_at ON {p}pending_restore (updated_at)";

    private String schemaDdl() {
        String tpl = sqlite ? SQLITE_SCHEMA : h2 ? H2_SCHEMA : ("POSTGRESQL".equals(cfg.type) ? PG_SCHEMA : MYSQL_SCHEMA);
        return tpl.replace("{p}", prefix);
    }

    private String forUpdate() {
        return sqlite ? "" : " FOR UPDATE";
    }

    private boolean tableExists(Connection c, String table) throws SQLException {
        String name = t(table);
        String sql;
        if (sqlite) {
            sql = "SELECT name FROM sqlite_master WHERE type='table' AND name=?";
        } else if (h2) {
            sql = "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE UPPER(TABLE_NAME)=UPPER(?)";
        } else if ("POSTGRESQL".equals(cfg.type)) {
            sql = "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=current_schema() AND table_name=?";
        } else {
            sql = "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=?";
        }
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && (sqlite ? rs.getString(1) != null : rs.getInt(1) > 0);
            }
        }
    }

    private void ensureSchema() throws Exception {
        // All schema work runs on the write thread: it touches the write connection.
        String result = write(() -> {
            Connection c = wc();
            boolean mysqlFamily = "MYSQL".equals(cfg.type) || "MARIADB".equals(cfg.type);
            String metaDdl = mysqlFamily
                    ? "CREATE TABLE IF NOT EXISTS `" + t("meta")
                    + "` (`meta_key` VARCHAR(64) NOT NULL, `meta_value` VARCHAR(255) NOT NULL, `updated_at` BIGINT NOT NULL, PRIMARY KEY (`meta_key`)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin"
                    : "CREATE TABLE IF NOT EXISTS " + t("meta")
                    + " (meta_key VARCHAR(64) NOT NULL PRIMARY KEY, meta_value VARCHAR(255) NOT NULL, updated_at BIGINT NOT NULL)";
            exec(c, metaDdl);
            String existing = null;
            try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + t("meta") + " WHERE meta_key='schema_version'")) {
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        existing = rs.getString(1);
                    }
                }
            }
            long now = System.currentTimeMillis();
            if (existing == null) {
                // Unmanaged existing tables without schema_version -> Fail-Closed.
                for (String tbl : new String[]{"accounts", "ip_bans", "pending_restore"}) {
                    if (tableExists(c, tbl)) {
                        throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(),
                                "schema: unmanaged tables without schema_version");
                    }
                }
                if (!sqlite) {
                    c.setAutoCommit(false);
                }
                boolean ok = false;
                try {
                    if (sqlite) {
                        exec(c, "BEGIN IMMEDIATE");
                    }
                    for (String ddl : schemaDdl().split(";\\s*\\n")) {
                        String s = ddl.trim();
                        if (!s.isEmpty()) {
                            exec(c, s);
                        }
                    }
                    insertMeta(c, "schema_version", "1", now);
                    insertMeta(c, "schema_updated_at", Long.toString(now), now);
                    insertMeta(c, "registration_gate", "0", now);
                    if (sqlite) {
                        exec(c, "COMMIT");
                    } else {
                        c.commit();
                    }
                    ok = true;
                } finally {
                    if (!ok) {
                        try {
                            if (sqlite) {
                                exec(c, "ROLLBACK");
                            } else {
                                c.rollback();
                            }
                        } catch (SQLException ignored) {
                            // ignore
                        }
                    }
                    if (!sqlite) {
                        try {
                            c.setAutoCommit(true);
                        } catch (SQLException ignored) {
                            // ignore
                        }
                    }
                }
                return "initialized";
            }
            long version;
            try {
                String trimmed = existing.trim();
                if (!trimmed.matches("[0-9]{1,10}")) {
                    throw new NumberFormatException();
                }
                version = Long.parseLong(trimmed);
            } catch (NumberFormatException e) {
                throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "schema_version is not a valid integer");
            }
            if (version != 1L) {
                throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(),
                        "db schema " + version + " is not supported (supported: 1)");
            }
            for (String tbl : new String[]{"meta", "accounts", "ip_bans", "pending_restore"}) {
                // meta exists (we just created it if missing) — for version==1 all four must exist.
                if (!tbl.equals("meta") && !tableExists(c, tbl)) {
                    throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "schema: missing table " + t(tbl));
                }
            }
            // Ensure registration_gate row exists.
            boolean hasGate;
            try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + t("meta") + " WHERE meta_key='registration_gate'");
                 ResultSet rs = ps.executeQuery()) {
                hasGate = rs.next();
            }
            if (!hasGate) {
                insertMeta(c, "registration_gate", "0", now);
            }
            return "verified";
        });
        if (!"verified".equals(result) && !"initialized".equals(result)) {
            throw new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "schema init failed");
        }
    }

    private void insertMeta(Connection c, String key, String value, long now) throws SQLException {
        String sql = sqlite || h2 ? "MERGE INTO " + t("meta") + " (meta_key, meta_value, updated_at) KEY(meta_key) VALUES (?,?,?)"
                : "INSERT INTO " + t("meta") + " (meta_key, meta_value, updated_at) VALUES (?,?,?) ON DUPLICATE KEY UPDATE meta_value=VALUES(meta_value), updated_at=VALUES(updated_at)";
        // Portable approach: try UPDATE then INSERT if no row (works on every backend, race-free enough under single write thread / gate).
        try (PreparedStatement up = c.prepareStatement("UPDATE " + t("meta") + " SET meta_value=?, updated_at=? WHERE meta_key=?")) {
            up.setString(1, value);
            up.setLong(2, now);
            up.setString(3, key);
            if (up.executeUpdate() > 0) {
                return;
            }
        }
        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + t("meta") + " (meta_key, meta_value, updated_at) VALUES (?,?,?)")) {
            ins.setString(1, key);
            ins.setString(2, value);
            ins.setLong(3, now);
            ins.executeUpdate();
        } catch (SQLException e) {
            // Concurrent initializer inserted the row: accept if it is now present.
            try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + t("meta") + " WHERE meta_key=?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return;
                    }
                }
            }
            throw e;
        }
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    // ------------------------------------------------------------------ read API

    public AccountRecord findAccountByUsernameLower(String usernameLower) throws StorageException {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + t("accounts") + " WHERE username_lower=?")) {
                ps.setString(1, usernameLower);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? mapAccount(rs) : null;
                }
            }
        });
    }

    public AccountRecord findAccountByUuid(String uuid) throws StorageException {
        if (uuid == null) {
            return null;
        }
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + t("accounts") + " WHERE uuid=?")) {
                ps.setString(1, uuid);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? mapAccount(rs) : null;
                }
            }
        });
    }

    public AccountRecord findAccountById(long id) throws StorageException {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + t("accounts") + " WHERE id=?")) {
                ps.setLong(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? mapAccount(rs) : null;
                }
            }
        });
    }

    public boolean isUsernameRegistered(String usernameLower) throws StorageException {
        return findAccountByUsernameLower(usernameLower) != null;
    }

    private static AccountRecord mapAccount(ResultSet rs) throws SQLException {
        return new AccountRecord(rs.getLong("id"), rs.getString("username_lower"), rs.getString("username_canonical"),
                rs.getString("uuid"), rs.getString("offline_uuid"), rs.getString("auth_source"),
                rs.getString("password_hash"), rs.getString("register_ip"), rs.getString("last_login_ip"),
                rs.getLong("register_time"), rs.getLong("last_login_time"), rs.getLong("password_updated_at"),
                rs.getInt("failed_attempts"), rs.getLong("first_fail_time"), rs.getLong("ban_until"),
                rs.getString("session_ip"), rs.getLong("session_expire_time"), rs.getLong("session_epoch"),
                rs.getLong("updated_at"));
    }

    // ------------------------------------------------------------------ registration / login / failures

    public static final class RegisterParams {
        public String usernameLower;
        public String usernameCanonical;
        public String uuid;
        public String offlineUuid;
        public String authSource;
        public String passwordHash;
        public String registerIp;
        public long now;
        public int maxAccountsPerIp;
        public boolean ipLimitApplies;
        public boolean autoLogin;
        public String sessionIp;
        public long sessionExpireTime;
        public String pendingRestoreKey;
    }

    public static final class RegisterResult {
        public final ResultCode code;
        public final long accountId;
        public final AccountRecord account;

        RegisterResult(ResultCode code, long accountId, AccountRecord account) {
            this.code = code;
            this.accountId = accountId;
            this.account = account;
        }
    }

    public RegisterResult register(RegisterParams p) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    if (!sqlite) {
                        lockGate(c);
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + t("accounts") + " WHERE username_lower=?")) {
                        ps.setString(1, p.usernameLower);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                return new RegisterResult(ResultCode.ERR_ALREADY_REGISTERED, 0, null);
                            }
                        }
                    }
                    // The per-IP registration limit only applies to password registrations
                    // (OFFLINE/UNKNOWN self-registration); premium auto-provision and ADMIN are exempt.
                    boolean passwordAccount = "OFFLINE".equals(p.authSource) || "UNKNOWN".equals(p.authSource);
                    if (p.ipLimitApplies && passwordAccount && p.maxAccountsPerIp > 0 && p.registerIp != null && !"ADMIN".equals(p.registerIp)) {
                        long count;
                        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + t("accounts")
                                + " WHERE register_ip=? AND auth_source IN ('OFFLINE','UNKNOWN')")) {
                            ps.setString(1, p.registerIp);
                            try (ResultSet rs = ps.executeQuery()) {
                                rs.next();
                                count = rs.getLong(1);
                            }
                        }
                        if (count >= p.maxAccountsPerIp) {
                            return new RegisterResult(ResultCode.ERR_REGISTER_IP_LIMIT, 0, null);
                        }
                    }
                    long id;
                    String sql = "INSERT INTO " + t("accounts") + " (username_lower, username_canonical, uuid, offline_uuid, auth_source,"
                            + " password_hash, register_ip, last_login_ip, register_time, last_login_time, password_updated_at,"
                            + " failed_attempts, first_fail_time, ban_until, session_ip, session_expire_time, session_epoch, updated_at)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,?,?,0,0,0,?,?,?,?)";
                    try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                        ps.setString(1, p.usernameLower);
                        ps.setString(2, p.usernameCanonical);
                        ps.setString(3, p.uuid);
                        ps.setString(4, p.offlineUuid);
                        ps.setString(5, p.authSource);
                        ps.setString(6, p.passwordHash);
                        ps.setString(7, p.registerIp);
                        if (p.autoLogin) {
                            ps.setString(8, p.registerIp);
                            ps.setLong(9, p.now);
                            ps.setLong(10, p.now);
                            ps.setLong(11, p.now);
                            ps.setString(12, p.sessionIp);
                            ps.setLong(13, p.sessionExpireTime);
                            ps.setLong(14, 1L);
                        } else {
                            ps.setString(8, null);
                            ps.setLong(9, p.now);
                            ps.setLong(10, 0L);
                            ps.setLong(11, 0L);
                            ps.setString(12, null);
                            ps.setLong(13, 0L);
                            ps.setLong(14, 0L);
                        }
                        ps.setLong(15, p.now);
                        ps.executeUpdate();
                        try (ResultSet keys = ps.getGeneratedKeys()) {
                            if (!keys.next()) {
                                throw new SQLException("no generated key");
                            }
                            id = keys.getLong(1);
                        }
                    }
                    if (p.pendingRestoreKey != null) {
                        // Backfill only account_id; updated_at (the optimistic-restore version) is
                        // intentionally left unchanged so the caller's in-memory row version stays valid.
                        try (PreparedStatement up = c.prepareStatement("UPDATE " + t("pending_restore")
                                + " SET account_id=? WHERE player_key=? AND account_id IS NULL")) {
                            up.setLong(1, id);
                            up.setString(2, p.pendingRestoreKey);
                            up.executeUpdate();
                        }
                    }
                    AccountRecord acc = selectById(c, id, false);
                    return new RegisterResult(ResultCode.OK, id, acc);
                });
            } catch (SQLException e) {
                if (isUniqueViolation(e)) {
                    return new RegisterResult(ResultCode.ERR_ALREADY_REGISTERED, 0, null);
                }
                throw e;
            }
        });
    }

    private void lockGate(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + t("meta") + " WHERE meta_key='registration_gate' FOR UPDATE");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
        }
    }

    private static boolean isUniqueViolation(SQLException e) {
        SQLException cur = e;
        while (cur != null) {
            String state = cur.getSQLState();
            int code = cur.getErrorCode();
            String msg = cur.getMessage() == null ? "" : cur.getMessage().toLowerCase(java.util.Locale.ROOT);
            // Only UNIQUE / PRIMARY KEY violations; CHECK/NOT NULL/FK violations are never "already exists".
            if ("23505".equals(state) || code == 1062 || code == 23505
                    || (msg.contains("unique constraint") || msg.contains("primary key") || msg.contains("duplicate entry"))) {
                return true;
            }
            cur = cur.getNextException();
        }
        return false;
    }

    private AccountRecord selectById(Connection c, long id, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM " + t("accounts") + " WHERE id=?" + (forUpdate ? forUpdate() : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        }
    }

    private AccountRecord selectByUsernameLower(Connection c, String lower, boolean forUpdate) throws SQLException {
        String sql = "SELECT * FROM " + t("accounts") + " WHERE username_lower=?" + (forUpdate ? forUpdate() : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, lower);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        }
    }

    public static final class LoginParams {
        public long accountId;
        /** If non-null, the current password_hash must equal this (guards against concurrent change). */
        public String expectedPasswordHash;
        /** If non-null, the current auth_source must equal this. */
        public String expectedSource;
        /** Set only for IP auto-login, using the epoch observed during account resolution. */
        public Long expectedSessionEpoch;
        public long now;
        public String ip;
        public boolean grantIpSession;
        public long sessionExpireTime;
        public String newPasswordHash;
        public String renameLower;
        public String renameCanonical;
        public String renameOfflineUuid;
        public String upgradeSourceTo;
        public String bindUuid;
    }

    public static final class LoginResult {
        public final AccountStatus status;
        public final AccountRecord account;
        public final long banRemainingMs;

        LoginResult(AccountStatus status, AccountRecord account, long banRemainingMs) {
            this.status = status;
            this.account = account;
            this.banRemainingMs = banRemainingMs;
        }
    }

    /**
     * Atomically applies a successful authentication (password/premium/ip-session/forcelogin),
     * including optional hash upgrade, rename, source upgrade and UUID binding. Re-checks the
     * verified hash, IP session and ban state inside the transaction.
     */
    public LoginResult completeLogin(LoginParams p) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    AccountRecord cur = selectById(c, p.accountId, true);
                    if (cur == null) {
                        return new LoginResult(AccountStatus.NOT_FOUND, null, 0);
                    }
                    if (p.expectedPasswordHash != null && !p.expectedPasswordHash.equals(cur.passwordHash)) {
                        return new LoginResult(AccountStatus.HASH_CHANGED, cur, 0);
                    }
                    if (p.expectedSource != null && !p.expectedSource.equals(cur.authSource)) {
                        return new LoginResult(AccountStatus.SOURCE_CHANGED, cur, 0);
                    }
                    if (cur.banUntil > p.now) {
                        return new LoginResult(AccountStatus.BANNED, cur, cur.banUntil - p.now);
                    }
                    // The queued request may predate a logout, password change or session renewal.
                    // Check the locked row and the time after acquiring it, before mutating anything.
                    if (p.expectedSessionEpoch != null && (cur.sessionEpoch != p.expectedSessionEpoch.longValue()
                            || !"OFFLINE".equals(cur.authSource) || p.ip == null || p.ip.isEmpty()
                            || !p.ip.equals(cur.sessionIp)
                            || cur.sessionExpireTime <= Math.max(p.now, System.currentTimeMillis()))) {
                        return new LoginResult(AccountStatus.IDENTITY_CONFLICT, cur, 0);
                    }
                    if (p.bindUuid != null && !p.bindUuid.equals(cur.uuid)) {
                        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + t("accounts") + " WHERE uuid=? AND id<>?")) {
                            ps.setString(1, p.bindUuid);
                            ps.setLong(2, cur.id);
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    return new LoginResult(AccountStatus.UUID_IN_USE, cur, 0);
                                }
                            }
                        }
                    }
                    if (p.renameLower != null && !p.renameLower.equals(cur.usernameLower)) {
                        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + t("accounts") + " WHERE username_lower=? AND id<>?")) {
                            ps.setString(1, p.renameLower);
                            ps.setLong(2, cur.id);
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    return new LoginResult(AccountStatus.IDENTITY_CONFLICT, cur, 0);
                                }
                            }
                        }
                    }
                    String sql = "UPDATE " + t("accounts") + " SET last_login_time=?, last_login_ip=?, failed_attempts=0,"
                            + " first_fail_time=0, ban_until=0, session_ip=?, session_expire_time=?, session_epoch=session_epoch+1,"
                            + " password_hash=?, password_updated_at=?, username_lower=?, username_canonical=?, offline_uuid=?,"
                            + " auth_source=?, uuid=?, updated_at=? WHERE id=?";
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setLong(1, p.now);
                        ps.setString(2, p.ip);
                        if (p.grantIpSession) {
                            ps.setString(3, p.ip);
                            ps.setLong(4, p.sessionExpireTime);
                        } else {
                            ps.setString(3, null);
                            ps.setLong(4, 0L);
                        }
                        ps.setString(5, p.newPasswordHash != null ? p.newPasswordHash : cur.passwordHash);
                        ps.setLong(6, p.newPasswordHash != null ? p.now : cur.passwordUpdatedAt);
                        ps.setString(7, p.renameLower != null ? p.renameLower : cur.usernameLower);
                        ps.setString(8, p.renameCanonical != null ? p.renameCanonical : cur.usernameCanonical);
                        ps.setString(9, p.renameOfflineUuid != null ? p.renameOfflineUuid : cur.offlineUuid);
                        ps.setString(10, p.upgradeSourceTo != null ? p.upgradeSourceTo : cur.authSource);
                        ps.setString(11, p.bindUuid != null ? p.bindUuid : cur.uuid);
                        ps.setLong(12, p.now);
                        ps.setLong(13, cur.id);
                        ps.executeUpdate();
                    }
                    AccountRecord after = selectById(c, cur.id, false);
                    return new LoginResult(AccountStatus.OK, after, 0);
                });
            } catch (SQLException e) {
                if (isUniqueViolation(e)) {
                    // Race: rename/bind collided with a concurrent insert.
                    return new LoginResult(AccountStatus.IDENTITY_CONFLICT, null, 0);
                }
                throw e;
            }
        });
    }

    public static final class FailureParams {
        public Long accountId;
        public String ip;
        public boolean accountEnabled;
        public boolean ipEnabled;
        public int accountThreshold;
        public long accountWindowMs;
        public long accountBanMs;
        public int ipThreshold;
        public long ipWindowMs;
        public long ipBanMs;
        public long now;
    }

    public static final class FailureOutcome {
        public final int failedAttempts;
        public final long accountBanUntil;
        public final long ipBanUntil;

        FailureOutcome(int failedAttempts, long accountBanUntil, long ipBanUntil) {
            this.failedAttempts = failedAttempts;
            this.accountBanUntil = accountBanUntil;
            this.ipBanUntil = ipBanUntil;
        }
    }

    /** Pure sliding-window/ban counter shared by account and IP dimensions (SCHEMA 5.4). */
    public static long[] nextFailure(int failed, long firstFail, long banUntil, long now, long windowMs, int threshold, long banMs) {
        if (banUntil > now) {
            return new long[]{failed, firstFail, banUntil};
        }
        if (banUntil > 0 && banUntil <= now) {
            failed = 0;
            firstFail = 0;
            banUntil = 0;
        }
        if (failed == 0 || firstFail == 0 || now - firstFail > windowMs) {
            failed = 1;
            firstFail = now;
        } else {
            failed = failed + 1;
        }
        if (failed >= threshold) {
            banUntil = now + banMs;
        }
        return new long[]{failed, firstFail, banUntil};
    }

    /**
     * Records a password failure atomically for the account dimension (if enabled and accountId
     * given) and/or the IP dimension (if enabled, confirmed IP and policy allows). Triggers a
     * temporary ban at the configured threshold and revokes any IP session on ban.
     */
    public FailureOutcome recordFailure(FailureParams p) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    int failedAttempts = 0;
                    long accountBanUntil = 0;
                    long ipBanUntil = 0;
                    if (p.accountEnabled && p.accountId != null) {
                        AccountRecord cur = selectById(c, p.accountId, true);
                        if (cur != null) {
                            long[] next = nextFailure(cur.failedAttempts, cur.firstFailTime, cur.banUntil, p.now,
                                    p.accountWindowMs, p.accountThreshold, p.accountBanMs);
                            failedAttempts = (int) next[0];
                            accountBanUntil = next[2];
                            boolean newBan = accountBanUntil > p.now;
                            String sql = newBan
                                    ? "UPDATE " + t("accounts") + " SET failed_attempts=?, first_fail_time=?, ban_until=?, updated_at=?,"
                                    + " session_ip=NULL, session_expire_time=0, session_epoch=session_epoch+1 WHERE id=?"
                                    : "UPDATE " + t("accounts") + " SET failed_attempts=?, first_fail_time=?, ban_until=?, updated_at=? WHERE id=?";
                            try (PreparedStatement ps = c.prepareStatement(sql)) {
                                ps.setInt(1, (int) next[0]);
                                ps.setLong(2, next[1]);
                                ps.setLong(3, next[2]);
                                ps.setLong(4, p.now);
                                ps.setLong(5, cur.id);
                                ps.executeUpdate();
                            }
                            if (newBan) {
                                deleteIpSessionsForAccount(c, cur.id, p.now);
                            }
                        }
                    }
                    if (p.ipEnabled && p.ip != null) {
                        recordIpFailure(c, p);
                        ipBanUntil = readIpBanUntil(c, p.ip);
                    }
                    return new FailureOutcome(failedAttempts, accountBanUntil, ipBanUntil);
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    private void deleteIpSessionsForAccount(Connection c, long accountId, long now) throws SQLException {
        // Sessions are cleared by the UPDATE above; this hook exists for clarity/extension.
    }

    private void recordIpFailure(Connection c, FailureParams p) throws SQLException {
        int failed = 0;
        long firstFail = 0;
        long banUntil = 0;
        boolean exists = false;
        try (PreparedStatement ps = c.prepareStatement("SELECT failed_attempts, first_fail_time, ban_until FROM " + t("ip_bans")
                + " WHERE ip_address=?" + forUpdate())) {
            ps.setString(1, p.ip);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    exists = true;
                    failed = rs.getInt(1);
                    firstFail = rs.getLong(2);
                    banUntil = rs.getLong(3);
                }
            }
        }
        long[] next = nextFailure(failed, firstFail, banUntil, p.now, p.ipWindowMs, p.ipThreshold, p.ipBanMs);
        if (exists) {
            try (PreparedStatement ps = c.prepareStatement("UPDATE " + t("ip_bans")
                    + " SET failed_attempts=?, first_fail_time=?, ban_until=?, updated_at=? WHERE ip_address=?")) {
                ps.setInt(1, (int) next[0]);
                ps.setLong(2, next[1]);
                ps.setLong(3, next[2]);
                ps.setLong(4, p.now);
                ps.setString(5, p.ip);
                ps.executeUpdate();
            }
        } else {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + t("ip_bans")
                    + " (ip_address, failed_attempts, first_fail_time, ban_until, updated_at) VALUES (?,?,?,?,?)")) {
                ps.setString(1, p.ip);
                ps.setInt(2, (int) next[0]);
                ps.setLong(3, next[1]);
                ps.setLong(4, next[2]);
                ps.setLong(5, p.now);
                ps.executeUpdate();
            }
        }
    }

    private long readIpBanUntil(Connection c, String ip) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT ban_until FROM " + t("ip_bans") + " WHERE ip_address=?")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public long findIpBanUntil(String ip) throws StorageException {
        if (ip == null) {
            return 0;
        }
        return read(c -> readIpBanUntil(c, ip));
    }

    private StorageException storageSql(SQLException e) {
        return new StorageException(ResultCode.ERR_STORAGE_UNAVAILABLE.code(), "database operation failed: " + safeMessage(e), e);
    }

    private static String safeMessage(Throwable e) {
        String m = e.getMessage();
        if (m == null) {
            return e.getClass().getSimpleName();
        }
        String lower = m.toLowerCase(java.util.Locale.ROOT);
        // Never leak connection strings/passwords that drivers may embed in messages.
        if (lower.contains("password") || lower.contains("jdbc:") || lower.contains("secret")) {
            return e.getClass().getSimpleName();
        }
        return m.length() > 160 ? m.substring(0, 160) : m;
    }

    // ------------------------------------------------------------------ account maintenance

    public enum ChangeResult {
        OK, NOT_FOUND, HASH_CHANGED
    }

    /** Changes a password (self-service checks old hash first; admin change resets failures/ban). */
    public ChangeResult changePassword(long accountId, String expectedOldHash, String newHash, boolean adminReset, long now) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    AccountRecord cur = selectById(c, accountId, true);
                    if (cur == null) {
                        return ChangeResult.NOT_FOUND;
                    }
                    if (expectedOldHash != null && !expectedOldHash.equals(cur.passwordHash)) {
                        return ChangeResult.HASH_CHANGED;
                    }
                    String sql = adminReset
                            ? "UPDATE " + t("accounts") + " SET password_hash=?, password_updated_at=?, session_ip=NULL,"
                            + " session_expire_time=0, session_epoch=session_epoch+1, failed_attempts=0, first_fail_time=0, ban_until=0, updated_at=? WHERE id=?"
                            : "UPDATE " + t("accounts") + " SET password_hash=?, password_updated_at=?, session_ip=NULL,"
                            + " session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?";
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setString(1, newHash);
                        ps.setLong(2, now);
                        ps.setLong(3, now);
                        ps.setLong(4, accountId);
                        ps.executeUpdate();
                    }
                    return ChangeResult.OK;
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    /** Revokes the IP session and bumps session_epoch (used by /logout and admin reset). */
    public boolean clearSession(long accountId, long now) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE " + t("accounts") + " SET session_ip=NULL,"
                            + " session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?")) {
                        ps.setLong(1, now);
                        ps.setLong(2, accountId);
                        return ps.executeUpdate() > 0;
                    }
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    /** Clears account failure counters and temporary ban (/unilogin unban <player>). Returns true when a row changed. */
    public boolean clearAccountFailures(long accountId, long now) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE " + t("accounts") + " SET failed_attempts=0,"
                            + " first_fail_time=0, ban_until=0, updated_at=? WHERE id=?")) {
                        ps.setLong(1, now);
                        ps.setLong(2, accountId);
                        return ps.executeUpdate() > 0;
                    }
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    /** Deletes an ip_bans row (/unilogin unban <ip>). Idempotent. */
    public boolean deleteIpBan(String ip, long now) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + t("ip_bans") + " WHERE ip_address=?")) {
                        ps.setString(1, ip);
                        return ps.executeUpdate() > 0;
                    }
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    public boolean deleteAccount(long accountId) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + t("accounts") + " WHERE id=?")) {
                        ps.setLong(1, accountId);
                        return ps.executeUpdate() > 0;
                    }
                    // pending_restore rows are intentionally retained (account_id becomes dangling).
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    public static final class BindOutcome {
        public final AccountStatus status;
        public final AccountRecord account;

        BindOutcome(AccountStatus status, AccountRecord account) {
            this.status = status;
            this.account = account;
        }
    }

    /**
     * Admin UUID binding: binds {@code uuid} and marks the account PREMIUM_VERIFIED, revoking
     * sessions. Idempotent when already bound to the same UUID. Refuses a different existing
     * binding ({@link AccountStatus#UUID_ALREADY_BOUND}) or a UUID owned by another account.
     */
    public BindOutcome bindUuidAdmin(long accountId, String uuid, long now) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    AccountRecord cur = selectById(c, accountId, true);
                    if (cur == null) {
                        return new BindOutcome(AccountStatus.NOT_FOUND, null);
                    }
                    if (cur.uuid != null) {
                        if (cur.uuid.equals(uuid)) {
                            if ("PREMIUM_VERIFIED".equals(cur.authSource)) {
                                return new BindOutcome(AccountStatus.OK, cur);
                            }
                            try (PreparedStatement ps = c.prepareStatement("UPDATE " + t("accounts") + " SET auth_source='PREMIUM_VERIFIED',"
                                    + " session_ip=NULL, session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?")) {
                                ps.setLong(1, now);
                                ps.setLong(2, cur.id);
                                ps.executeUpdate();
                            }
                            return new BindOutcome(AccountStatus.OK, selectById(c, cur.id, false));
                        }
                        return new BindOutcome(AccountStatus.UUID_ALREADY_BOUND, cur);
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + t("accounts") + " WHERE uuid=? AND id<>?")) {
                        ps.setString(1, uuid);
                        ps.setLong(2, cur.id);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                return new BindOutcome(AccountStatus.UUID_IN_USE, cur);
                            }
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("UPDATE " + t("accounts") + " SET uuid=?, auth_source='PREMIUM_VERIFIED',"
                            + " session_ip=NULL, session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?")) {
                        ps.setString(1, uuid);
                        ps.setLong(2, now);
                        ps.setLong(3, cur.id);
                        ps.executeUpdate();
                    }
                    return new BindOutcome(AccountStatus.OK, selectById(c, cur.id, false));
                });
            } catch (SQLException e) {
                if (isUniqueViolation(e)) {
                    return new BindOutcome(AccountStatus.UUID_IN_USE, null);
                }
                throw storageSql(e);
            }
        });
    }

    // ------------------------------------------------------------------ pending_restore

    public PendingRestore findPendingRestore(String playerKey) throws StorageException {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + t("pending_restore") + " WHERE player_key=?")) {
                ps.setString(1, playerKey);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? mapPending(rs) : null;
                }
            }
        });
    }

    private static PendingRestore mapPending(ResultSet rs) throws SQLException {
        long accountId = rs.getLong("account_id");
        Long acc = rs.wasNull() ? null : accountId;
        return new PendingRestore(rs.getString("player_key"), acc, rs.getString("dimension"), rs.getDouble("pos_x"),
                rs.getDouble("pos_y"), rs.getDouble("pos_z"), rs.getFloat("yaw"), rs.getFloat("pitch"),
                rs.getBytes("inventory_backup"), rs.getString("backup_format"), rs.getString("backup_sha256"),
                rs.getLong("created_at"), rs.getLong("updated_at"));
    }

    /**
     * Inserts a pending_restore row if none exists for the player. Existing rows are authoritative
     * and are never overwritten (only a missing account_id may be filled). On SQLite the insert
     * runs with synchronous=FULL and is restored to the configured mode afterwards.
     *
     * @return the authoritative row after the operation
     */
    public PendingRestore insertPendingRestoreIfAbsent(PendingRestore r) throws StorageException {
        boolean full = sqlite && !"FULL".equalsIgnoreCase(cfg.sqliteSynchronous);
        return write(() -> {
            if (full) {
                // PRAGMA must run on the write connection outside a transaction; keep PRAGMA ->
                // INSERT -> restore PRAGMA inside a single write() callable so no queued write can
                // interleave and observe the temporary synchronous mode.
                try (Statement st = writeConn.createStatement()) {
                    st.execute("PRAGMA synchronous = FULL");
                }
            }
            try {
                return tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + t("pending_restore") + " WHERE player_key=?" + forUpdate())) {
                        ps.setString(1, r.playerKey);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                PendingRestore existing = mapPending(rs);
                                if (existing.accountId == null && r.accountId != null) {
                                    try (PreparedStatement up = c.prepareStatement("UPDATE " + t("pending_restore")
                                            + " SET account_id=?, updated_at=? WHERE player_key=? AND account_id IS NULL")) {
                                        up.setLong(1, r.accountId);
                                        up.setLong(2, r.updatedAt);
                                        up.setString(3, r.playerKey);
                                        up.executeUpdate();
                                    }
                                    existing = new PendingRestore(existing.playerKey, r.accountId, existing.dimension,
                                            existing.posX, existing.posY, existing.posZ, existing.yaw, existing.pitch,
                                            existing.inventoryBackup, existing.backupFormat, existing.backupSha256,
                                            existing.createdAt, r.updatedAt);
                                }
                                return existing;
                            }
                        }
                    }
                    try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + t("pending_restore")
                            + " (player_key, account_id, dimension, pos_x, pos_y, pos_z, yaw, pitch, inventory_backup,"
                            + " backup_format, backup_sha256, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                        ins.setString(1, r.playerKey);
                        if (r.accountId == null) {
                            ins.setNull(2, java.sql.Types.BIGINT);
                        } else {
                            ins.setLong(2, r.accountId);
                        }
                        ins.setString(3, r.dimension);
                        ins.setDouble(4, r.posX);
                        ins.setDouble(5, r.posY);
                        ins.setDouble(6, r.posZ);
                        ins.setFloat(7, r.yaw);
                        ins.setFloat(8, r.pitch);
                        if (r.inventoryBackup == null) {
                            // PostgreSQL maps VARBINARY to bytea, while BLOB selects an OID.
                            ins.setNull(9, java.sql.Types.VARBINARY);
                            ins.setNull(10, java.sql.Types.VARCHAR);
                            ins.setNull(11, java.sql.Types.VARCHAR);
                        } else {
                            ins.setBytes(9, r.inventoryBackup);
                            ins.setString(10, r.backupFormat);
                            ins.setString(11, r.backupSha256);
                        }
                        ins.setLong(12, r.createdAt);
                        ins.setLong(13, r.updatedAt);
                        ins.executeUpdate();
                    }
                    return r;
                });
            } catch (SQLException e) {
                if (isUniqueViolation(e)) {
                    try (PreparedStatement ps = wc().prepareStatement("SELECT * FROM " + t("pending_restore") + " WHERE player_key=?")) {
                        ps.setString(1, r.playerKey);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? mapPending(rs) : null;
                        }
                    } catch (SQLException e2) {
                        throw storageSql(e2);
                    }
                }
                throw storageSql(e);
            } finally {
                if (full) {
                    try (Statement st = writeConn.createStatement()) {
                        st.execute("PRAGMA synchronous = " + cfg.sqliteSynchronous);
                    } catch (SQLException ignored) {
                        error.accept("failed to restore SQLite synchronous mode after pending_restore write");
                    }
                }
            }
        });
    }

    /**
     * Backfills {@code account_id} on an existing pending_restore row for a resolved account
     * (e.g. an offline account that logs in again). Only a NULL account_id is filled; position,
     * inventory snapshot and {@code updated_at} (optimistic restore version) stay unchanged.
     *
     * @return the authoritative row after the operation (or {@code null} if it disappeared)
     */
    public PendingRestore backfillPendingRestoreAccount(String playerKey, long accountId, long now) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement up = c.prepareStatement("UPDATE " + t("pending_restore")
                            + " SET account_id=? WHERE player_key=? AND account_id IS NULL")) {
                        up.setLong(1, accountId);
                        up.setString(2, playerKey);
                        up.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + t("pending_restore") + " WHERE player_key=?")) {
                        ps.setString(1, playerKey);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? mapPending(rs) : null;
                        }
                    }
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    /**
     * Recovery-commit deletion: removes the row only when its {@code updated_at} still equals the
     * version that was restored (optimistic guard). Returns true when this call deleted the row
     * OR the row no longer exists; returns false when a row with a different/newer version is
     * still present (callers must Fail-Closed and keep recovery data).
     */
    public boolean consumePendingRestore(String playerKey, long expectedUpdatedAt) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement del = c.prepareStatement("DELETE FROM " + t("pending_restore")
                            + " WHERE player_key=? AND updated_at=?")) {
                        del.setString(1, playerKey);
                        del.setLong(2, expectedUpdatedAt);
                        if (del.executeUpdate() > 0) {
                            return true;
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + t("pending_restore") + " WHERE player_key=?")) {
                        ps.setString(1, playerKey);
                        try (ResultSet rs = ps.executeQuery()) {
                            return !rs.next();
                        }
                    }
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    /**
     * Deletes a pending_restore row after a successful restore. Optimistic guard: when
     * {@code expectedUpdatedAt > 0} the row must still carry that version; 0 affected rows is
     * treated as idempotent success.
     */
    public boolean deletePendingRestore(String playerKey, long expectedUpdatedAt) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    String sql = expectedUpdatedAt > 0
                            ? "DELETE FROM " + t("pending_restore") + " WHERE player_key=? AND updated_at=?"
                            : "DELETE FROM " + t("pending_restore") + " WHERE player_key=?";
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setString(1, playerKey);
                        if (expectedUpdatedAt > 0) {
                            ps.setLong(2, expectedUpdatedAt);
                        }
                        ps.executeUpdate();
                    }
                    return true;
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    // ------------------------------------------------------------------ purge & maintenance

    public static final class PurgeResult {
        public final int accountsDeleted;
        public final int restoresDeleted;
        public final boolean complete;

        public PurgeResult(int accountsDeleted, int restoresDeleted, boolean complete) {
            this.accountsDeleted = accountsDeleted;
            this.restoresDeleted = restoresDeleted;
            this.complete = complete;
        }
    }

    /**
     * Deletes accounts inactive for at least {@code days} days (not currently online, not under an
     * active ban) in batches of 500, together with their pending_restore rows and rows updated
     * before the cutoff. Already committed batches stay committed when a later batch fails (partial).
     */
    public PurgeResult purge(int days, long now, Set<Long> onlineAccountIds) throws StorageException {
        final long cutoff = now - days * 86_400_000L;
        final Set<Long> online = onlineAccountIds == null ? java.util.Collections.emptySet() : new HashSet<>(onlineAccountIds);
        int accounts = 0;
        int restores = 0;
        while (true) {
            try {
                int[] batch = write(() -> {
                    try {
                        return tx(c -> {
                            List<Long> ids = new ArrayList<>();
                            // A full page of online accounts must not hide later inactive players.
                            // Lock candidates until the snapshot and account deletes commit together.
                            String sql = "SELECT id FROM " + t("accounts") + " WHERE COALESCE(NULLIF(last_login_time,0), register_time) < ?"
                                    + " AND (ban_until = 0 OR ban_until <= ?) ORDER BY id LIMIT ?" + forUpdate();
                            try (PreparedStatement ps = c.prepareStatement(sql)) {
                                ps.setLong(1, cutoff);
                                ps.setLong(2, now);
                                ps.setLong(3, 500L + online.size());
                                try (ResultSet rs = ps.executeQuery()) {
                                    while (ids.size() < 500 && rs.next()) {
                                        long id = rs.getLong(1);
                                        if (!online.contains(id)) {
                                            ids.add(id);
                                        }
                                    }
                                }
                            }
                            int rdel = 0;
                            int adel = 0;
                            if (!ids.isEmpty()) {
                                String in = placeholders(ids.size());
                                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + t("pending_restore") + " WHERE account_id IN (" + in + ")")) {
                                    for (int i = 0; i < ids.size(); i++) {
                                        ps.setLong(i + 1, ids.get(i));
                                    }
                                    rdel = ps.executeUpdate();
                                }
                                try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + t("accounts") + " WHERE id IN (" + in + ")")) {
                                    for (int i = 0; i < ids.size(); i++) {
                                        ps.setLong(i + 1, ids.get(i));
                                    }
                                    adel = ps.executeUpdate();
                                }
                            }
                            // /unregister intentionally leaves a recoverable snapshot. Expire it by
                            // age, even when there are no eligible accounts in this batch.
                            try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + t("pending_restore") + " WHERE updated_at < ?")) {
                                ps.setLong(1, cutoff);
                                rdel += ps.executeUpdate();
                            }
                            return new int[]{adel, rdel};
                        });
                    } catch (SQLException e) {
                        throw storageSql(e);
                    }
                });
                accounts += batch[0];
                restores += batch[1];
                if (batch[0] < 500) {
                    return new PurgeResult(accounts, restores, true);
                }
            } catch (StorageException e) {
                return new PurgeResult(accounts, restores, false);
            }
        }
    }

    private static String placeholders(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('?');
        }
        return sb.toString();
    }

    /** Deletes expired ip_bans rows (see SCHEMA 2.3). */
    public int cleanupExpiredIpBans(long now, long windowMs) throws StorageException {
        return write(() -> {
            try {
                return tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + t("ip_bans")
                            + " WHERE (ban_until > 0 AND ban_until <= ?) OR (ban_until = 0 AND first_fail_time > 0 AND first_fail_time + ? <= ?)")) {
                        ps.setLong(1, now);
                        ps.setLong(2, windowMs);
                        ps.setLong(3, now);
                        return ps.executeUpdate();
                    }
                });
            } catch (SQLException e) {
                throw storageSql(e);
            }
        });
    }

    // ------------------------------------------------------------------ shutdown

    /**
     * Stops accepting writes, drains queued writes (bounded by shutdownDrainTimeoutMs), runs
     * {@code PRAGMA wal_checkpoint(TRUNCATE)} on SQLite, then closes all connections.
     */
    public void shutdown() {
        acceptingWrites = false;
        long deadline = System.currentTimeMillis() + cfg.shutdownDrainTimeoutMs;
        synchronized (drainMonitor) {
            while (pendingWrites.get() > 0) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    break;
                }
                try {
                    drainMonitor.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (pendingWrites.get() > 0) {
            warn.accept("write queue drain timed out with " + pendingWrites.get() + " pending write(s)");
        }
        if (sqlite && ready) {
            try {
                internalWrite(() -> {
                    try (Statement st = writeConn.createStatement(); ResultSet rs = st.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
                        if (rs.next()) {
                            int busy = rs.getInt(1);
                            int log = rs.getInt(2);
                            int checkpointed = rs.getInt(3);
                            if (busy != 0 || log != checkpointed) {
                                warn.accept("wal_checkpoint(TRUNCATE) busy=" + busy + " log=" + log + " checkpointed=" + checkpointed);
                            }
                        }
                    }
                    return null;
                });
            } catch (Exception e) {
                warn.accept("wal_checkpoint failed: " + e.getClass().getSimpleName());
            }
        }
        stopWriteThread = true;
        if (writeThread != null) {
            try {
                writeThread.join(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        ready = false;
        closeQuietly();
    }

    private void closeQuietly() {
        for (Connection c : readPoolAll) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
        readPool.clear();
        readPoolAll.clear();
        if (writeConn != null) {
            try {
                writeConn.close();
            } catch (Exception ignored) {
                // ignore
            }
            writeConn = null;
        }
        if (hikari != null) {
            try {
                hikari.close();
            } catch (Exception ignored) {
                // ignore
            }
            hikari = null;
        }
    }

    @Override
    public void close() {
        shutdown();
    }
}
