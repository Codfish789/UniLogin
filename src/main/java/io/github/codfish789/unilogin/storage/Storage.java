package io.github.codfish789.unilogin.storage;

import io.github.codfish789.unilogin.core.Config;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JDBC storage layer: schema initialization (SCHEMA.md §4.6), single serialized write queue
 * (SCHEMA.md §7), SQLite WAL/NORMAL/busy_timeout, checkpoint on shutdown, FULL-synchronous path for
 * pending_restore, fail-closed availability tracking and background re-initialization entry point.
 */
public final class Storage {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    public enum Type {
        SQLITE, H2, MYSQL, MARIADB, POSTGRESQL;

        static Type parse(String s) {
            try {
                return valueOf(s == null ? "SQLITE" : s.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return SQLITE;
            }
        }
    }

    @FunctionalInterface
    public interface SqlFunction<T> {
        T apply(Connection connection) throws SQLException;
    }

    /** Deterministic schema/configuration failures: reconnect will not fix them. */
    public static final class SchemaException extends Exception {
        private static final long serialVersionUID = 1L;

        SchemaException(String message) {
            super(message);
        }
    }

    private final Path gameDir;
    private final Config cfg;
    private final Type type;
    private final String prefix;

    private volatile boolean available;
    private volatile boolean accepting;
    private volatile boolean deterministicFailure;
    private volatile String lastFailure;
    private boolean sqliteFullForced;

    private Connection writerConn;
    private Driver jdbcDriver;
    private volatile ReadPool readPool;
    private BlockingQueue<WriteTask<?>> writeQueue;
    private Thread writerThread;

    private static final class WriteTask<T> {
        final SqlFunction<T> fn;
        final boolean full;
        final CompletableFuture<T> future = new CompletableFuture<>();

        WriteTask(SqlFunction<T> fn, boolean full) {
            this.fn = fn;
            this.full = full;
        }
    }

    public Storage(Path gameDir, Config cfg) {
        this.gameDir = gameDir;
        this.cfg = cfg;
        this.type = Type.parse(cfg.storageType);
        this.prefix = cfg.tablePrefix;
    }

    public Type getType() {
        return type;
    }

    public boolean isAvailable() {
        return available;
    }

    public boolean isDeterministicFailure() {
        return deterministicFailure;
    }

    public String lastFailure() {
        return lastFailure;
    }

    public String backendName() {
        return type.name();
    }

    /** Whether SELECT ... FOR UPDATE row locks are supported (all backends except SQLite, which serializes writes). */
    public boolean useForUpdate() {
        return type != Type.SQLITE;
    }

    // ------------------------------------------------------------------ init / shutdown

    /** Initializes the pool, schema and write queue. Idempotent; returns whether storage is ready. */
    public synchronized boolean init() {
        if (available) {
            return true;
        }
        closeResourcesQuietly();
        try {
            loadDriver();
            writerConn = openWriteConnection();
            verifyAndInitSchema();
            if (type == Type.SQLITE) {
                sqliteFullForced = false;
            }
            readPool = new ReadPool();
            writeQueue = new ArrayBlockingQueue<>(Math.max(64, cfg.writeQueueCapacity));
            accepting = true;
            writerThread = new Thread(this::writerLoop, "UniLogin-Write");
            writerThread.setDaemon(true);
            writerThread.start();
            available = true;
            deterministicFailure = false;
            lastFailure = null;
            LOG.info("UniLogin: storage ready (backend={}, schemaVersion=1, writeQueueCapacity={})",
                    type.name(), cfg.writeQueueCapacity);
            return true;
        } catch (SchemaException e) {
            deterministicFailure = true;
            lastFailure = "schema: " + e.getMessage();
            LOG.error("UniLogin: storage schema check failed (fail-closed): {}", e.getMessage());
            closeResourcesQuietly();
            return false;
        } catch (Throwable e) {
            lastFailure = safeError(e);
            LOG.error("UniLogin: storage initialization failed (fail-closed): {}", lastFailure);
            closeResourcesQuietly();
            return false;
        }
    }

    /** Background reconnect entry point; only retries while unavailable. */
    public synchronized boolean attemptReconnect() {
        if (available) {
            return true;
        }
        return init();
    }

    /** Graceful shutdown: stop accepting, drain queued writes, checkpoint, close resources. */
    public void close() {
        accepting = false;
        available = false;
        Thread wt = writerThread;
        if (wt != null) {
            try {
                wt.join(Math.max(1000L, cfg.shutdownDrainTimeoutMs));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (wt.isAlive()) {
                LOG.error("UniLogin: write queue did not drain within {} ms; {} task(s) left (uncommitted writes rolled back)",
                        cfg.shutdownDrainTimeoutMs, writeQueue == null ? 0 : writeQueue.size());
            }
        }
        // M-05: close readPool BEFORE wal_checkpoint(TRUNCATE) so idle read snapshots never block WAL truncation.
        if (readPool != null) {
            readPool.closeAll();
            readPool = null;
        }
        if (type == Type.SQLITE && writerConn != null) {
            try (Statement st = writerConn.createStatement(); ResultSet rs = st.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
                if (rs.next()) {
                    int busy = rs.getInt(1);
                    int log = rs.getInt(2);
                    int checkpointed = rs.getInt(3);
                    if (busy != 0 || log != checkpointed) {
                        LOG.warn("UniLogin: sqlite wal_checkpoint(TRUNCATE) incomplete: busy={}, log={}, checkpointed={}", busy, log, checkpointed);
                    } else {
                        LOG.info("UniLogin: sqlite wal_checkpoint(TRUNCATE) ok (busy=0, log={}, checkpointed={})", log, checkpointed);
                    }
                }
            } catch (Exception e) {
                LOG.error("UniLogin: sqlite checkpoint on shutdown failed: {}", safeError(e));
            }
        }
        closeResourcesQuietly();
        LOG.info("UniLogin: storage closed");
    }

    /** Closes resources without checkpoint/drain (used after failed init and by tests). */
    public synchronized void closeResourcesQuietly() {
        accepting = false;
        available = false;
        if (readPool != null) {
            readPool.closeAll();
            readPool = null;
        }
        if (writerConn != null) {
            try {
                if (!writerConn.isClosed()) {
                    writerConn.close();
                }
            } catch (Exception ignored) {
                // ignore
            }
            writerConn = null;
        }
        Thread wt = writerThread;
        writerThread = null;
        if (wt != null && wt != Thread.currentThread()) {
            wt.interrupt();
            try {
                wt.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (writeQueue != null) {
            for (WriteTask<?> t : writeQueue) {
                t.future.completeExceptionally(new StorageException("storage closed before write executed"));
            }
            writeQueue.clear();
        }
    }

    // ------------------------------------------------------------------ read/write API

    /** Executes a read-only SQL function on a pooled read connection (auto-commit). */
    public <T> T read(SqlFunction<T> fn) {
        // A reconnect can replace the pool during the callback. Return the connection
        // only to the pool that issued it, even if that pool has since been retired.
        ReadPool pool = readPool;
        if (!available || pool == null) {
            throw new StorageException("storage unavailable");
        }
        Connection c;
        try {
            c = pool.borrow();
        } catch (SQLException e) {
            throw new StorageException("connection acquisition failed (" + safeSqlState(e) + ")", e);
        }
        try {
            if (!available || readPool != pool) {
                throw new StorageException("storage unavailable");
            }
            return fn.apply(c);
        } catch (SQLException e) {
            throw new StorageException("read failed (" + safeSqlState(e) + ")", e);
        } finally {
            pool.release(c);
        }
    }

    /** Submits a transactional write on the single serialized writer thread and waits for it. */
    public <T> T write(SqlFunction<T> fn) {
        return submit(fn, false);
    }

    /**
     * Like {@link #write}, but on SQLite switches the writer connection to {@code synchronous=FULL}
     * around the transaction (pending_restore critical writes; SCHEMA.md §9.3).
     */
    public <T> T writeFull(SqlFunction<T> fn) {
        return submit(fn, true);
    }

    private <T> T submit(SqlFunction<T> fn, boolean full) {
        if (!available || !accepting) {
            throw new StorageException("storage unavailable or shutting down");
        }
        BlockingQueue<WriteTask<?>> q = writeQueue;
        if (q == null) {
            throw new StorageException("storage unavailable");
        }
        WriteTask<T> task = new WriteTask<>(fn, full);
        boolean offered;
        try {
            offered = q.offer(task, Math.max(1, cfg.writeQueueOfferTimeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("interrupted while queueing write");
        }
        if (!offered) {
            throw new StorageException("write queue full or timed out (" + cfg.writeQueueOfferTimeoutMs + " ms)");
        }
        try {
            return task.future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("interrupted while waiting for write");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof StorageException se) {
                throw se;
            }
            if (cause instanceof RuntimeException re) {
                throw new StorageException("write failed: " + re.getClass().getSimpleName(), re);
            }
            throw new StorageException("write failed", cause);
        }
    }

    private void writerLoop() {
        while (true) {
            WriteTask<?> task;
            try {
                task = writeQueue.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (task == null) {
                if (!accepting && writeQueue.isEmpty()) {
                    break;
                }
                continue;
            }
            runTask(task);
        }
        // fail any late tasks (only possible after close cleared/raced)
        WriteTask<?> t;
        while ((t = writeQueue.poll()) != null) {
            t.future.completeExceptionally(new StorageException("storage closed"));
        }
    }

    private <T> void runTask(WriteTask<T> task) {
        boolean syncSwitched = false;
        try {
            if (task.full && type == Type.SQLITE) {
                try (Statement st = writerConn.createStatement()) {
                    st.execute("PRAGMA synchronous = FULL");
                    syncSwitched = true;
                }
            }
            writerConn.setAutoCommit(false);
            T result;
            try {
                result = task.fn.apply(writerConn);
                writerConn.commit();
            } catch (Throwable e) {
                try {
                    writerConn.rollback();
                } catch (Exception ignored) {
                    // rollback best-effort
                }
                try {
                    writerConn.setAutoCommit(true);
                } catch (Exception ignored) {
                    // ignore
                }
                throw e;
            }
            writerConn.setAutoCommit(true);
            task.future.complete(result);
        } catch (Throwable e) {
            Throwable wrapped = wrapWriteError(e);
            if (isConnectionFailure(e)) {
                available = false;
                LOG.error("UniLogin: storage connection failure during write; entering fail-closed state ({})", safeError(e));
            }
            task.future.completeExceptionally(wrapped);
        } finally {
            if (syncSwitched) {
                try (Statement st = writerConn.createStatement()) {
                    String mode = "FULL".equalsIgnoreCase(cfg.sqliteSynchronous) ? "FULL" : "NORMAL";
                    st.execute("PRAGMA synchronous = " + mode);
                } catch (Exception e) {
                    LOG.error("UniLogin: failed to restore sqlite synchronous pragma: {}", safeError(e));
                }
            }
        }
    }

    private static Throwable wrapWriteError(Throwable e) {
        if (e instanceof StorageException) {
            return e;
        }
        if (e instanceof SQLException se) {
            return new StorageException("write failed (" + safeSqlState(se) + ")", se);
        }
        if (e instanceof RuntimeException re) {
            return new StorageException("write failed: " + re.getClass().getSimpleName(), re);
        }
        return new StorageException("write failed", e);
    }

    private static boolean isConnectionFailure(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof SQLException se) {
                String state = se.getSQLState();
                if (state != null && state.startsWith("08")) {
                    return true;
                }
                String msg = se.getMessage();
                if (msg != null) {
                    String m = msg.toLowerCase(Locale.ROOT);
                    if (m.contains("connection is closed") || m.contains("database connection closed")
                            || m.contains("connection closed") || m.contains("connection is not open")) {
                        return true;
                    }
                }
            }
            t = t.getCause();
        }
        return false;
    }

    private static String safeSqlState(SQLException e) {
        String s = e.getSQLState();
        return s == null ? e.getClass().getSimpleName() : s;
    }

    private static String safeError(Throwable e) {
        if (e instanceof SQLException se) {
            return se.getClass().getSimpleName() + " state=" + safeSqlState(se);
        }
        if (e instanceof ClassNotFoundException || e instanceof NoClassDefFoundError) {
            return e.getClass().getSimpleName() + " " + e.getMessage();
        }
        return e.getClass().getSimpleName();
    }

    // ------------------------------------------------------------------ connections / pool

    private void loadDriver() throws Exception {
        String driver;
        switch (type) {
            case H2:
                driver = "org.h2.Driver";
                break;
            case MYSQL:
                driver = "com.mysql.cj.jdbc.Driver";
                break;
            case MARIADB:
                driver = "org.mariadb.jdbc.Driver";
                break;
            case POSTGRESQL:
                driver = "org.postgresql.Driver";
                break;
            default:
                driver = "org.sqlite.JDBC";
                break;
        }
        Class<?> cls = Class.forName(driver);
        jdbcDriver = (Driver) cls.getDeclaredConstructor().newInstance();
    }

    /** M-05: builds JDBC connection properties with backend-appropriate timeout units (seconds for PostgreSQL, ms for MySQL/MariaDB). */
    public static Properties remoteConnectionProperties(Type type, Config cfg) {
        Properties props = new Properties();
        props.setProperty("user", cfg.jdbcUsername == null ? "" : cfg.jdbcUsername);
        props.setProperty("password", cfg.jdbcPassword == null ? "" : cfg.jdbcPassword);
        if (type == Type.POSTGRESQL) {
            props.setProperty("connectTimeout", "5");
            props.setProperty("socketTimeout", "15");
        } else {
            props.setProperty("connectTimeout", "5000");
            props.setProperty("socketTimeout", "15000");
        }
        return props;
    }

    private String jdbcUrl(boolean writer) {
        if (type == Type.SQLITE) {
            Path file = gameDir.resolve(cfg.sqliteFile).toAbsolutePath().normalize();
            try {
                if (file.getParent() != null) {
                    Files.createDirectories(file.getParent());
                }
            } catch (Exception ignored) {
                // let sqlite report if unwritable
            }
            // writer uses BEGIN IMMEDIATE to avoid read->write upgrade deadlocks (SCHEMA §5.3)
            return "jdbc:sqlite:" + file + (writer ? "?transaction_mode=IMMEDIATE" : "");
        }
        if (type == Type.H2) {
            Path file = gameDir.resolve(cfg.h2File).toAbsolutePath().normalize();
            try {
                if (file.getParent() != null) {
                    Files.createDirectories(file.getParent());
                }
            } catch (Exception ignored) {
                // ignore
            }
            return "jdbc:h2:file:" + file + ";DB_CLOSE_ON_EXIT=FALSE";
        }
        return cfg.jdbcUrl;
    }

    private Connection openDirectOrManager(String url, Properties props) throws SQLException {
        Driver d = jdbcDriver;
        if (d != null) {
            Connection c = d.connect(url, props);
            if (c != null) {
                return c;
            }
        }
        return DriverManager.getConnection(url, props);
    }

    private Connection connect(boolean writer) throws SQLException {
        String url = jdbcUrl(writer);
        if (type == Type.SQLITE) {
            return openDirectOrManager(url, new Properties());
        }
        if (type == Type.H2) {
            // M-06: unified H2 credentials ("sa"/"") with fallback to ""/"" on SQLState 28000 for legacy DBs.
            Properties primary = new Properties();
            primary.setProperty("user", "sa");
            primary.setProperty("password", "");
            try {
                return openDirectOrManager(url, primary);
            } catch (SQLException e) {
                if ("28000".equals(e.getSQLState()) || e.getErrorCode() == 28000) {
                    Properties fallback = new Properties();
                    fallback.setProperty("user", "");
                    fallback.setProperty("password", "");
                    return openDirectOrManager(url, fallback);
                }
                throw e;
            }
        }
        Properties props = remoteConnectionProperties(type, cfg);
        return openDirectOrManager(url, props);
    }

    private Connection openWriteConnection() throws SQLException {
        Connection c = connect(true);
        try {
            if (type == Type.SQLITE) {
                try (Statement st = c.createStatement()) {
                    st.execute("PRAGMA busy_timeout = " + cfg.sqliteBusyTimeoutMs);
                    st.execute("PRAGMA foreign_keys = ON");
                    try (ResultSet rs = st.executeQuery("PRAGMA journal_mode = WAL")) {
                        if (!rs.next() || !"wal".equalsIgnoreCase(rs.getString(1))) {
                            throw new SQLException("sqlite WAL mode could not be enabled");
                        }
                    }
                    st.execute("PRAGMA synchronous = " + ("FULL".equalsIgnoreCase(cfg.sqliteSynchronous) ? "FULL" : "NORMAL"));
                    st.execute("PRAGMA wal_autocheckpoint = " + cfg.sqliteWalAutocheckpointPages);
                }
            } else if (type == Type.H2) {
                try (Statement st = c.createStatement()) {
                    st.execute("SET WRITE_DELAY 0");
                }
            }
            if (!c.getAutoCommit()) {
                c.setAutoCommit(true);
            }
            return c;
        } catch (SQLException e) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
            throw e;
        }
    }

    private Connection openReadConnection() throws SQLException {
        Connection c = connect(false);
        try {
            if (type == Type.SQLITE) {
                try (Statement st = c.createStatement()) {
                    st.execute("PRAGMA busy_timeout = " + cfg.sqliteBusyTimeoutMs);
                    st.execute("PRAGMA query_only = ON");
                }
            }
            return c;
        } catch (SQLException e) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
            throw e;
        }
    }

    private final class ReadPool {
        private final LinkedBlockingQueue<Connection> idle = new LinkedBlockingQueue<>();
        private final AtomicInteger created = new AtomicInteger();
        private final int max;
        private volatile boolean closed;

        ReadPool() {
            this.max = Math.max(1, cfg.poolMaximumPoolSize);
        }

        Connection borrow() throws SQLException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(100, cfg.poolConnectionTimeoutMs));
            while (true) {
                if (closed) {
                    throw new SQLException("read pool closed");
                }
                Connection c = idle.poll();
                if (c != null) {
                    if (usable(c)) {
                        return c;
                    }
                    closeQuietly(c);
                    created.decrementAndGet();
                    continue;
                }
                int n = created.get();
                if (n < max) {
                    if (created.compareAndSet(n, n + 1)) {
                        try {
                            return openReadConnection();
                        } catch (SQLException | RuntimeException e) {
                            created.decrementAndGet();
                            throw e;
                        }
                    }
                    continue;
                }
                long rem = deadline - System.nanoTime();
                if (rem <= 0) {
                    throw new SQLException("connection acquisition timed out");
                }
                try {
                    c = idle.poll(Math.min(rem, 200_000_000L), TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while waiting for a read connection");
                }
                if (c != null) {
                    if (usable(c)) {
                        return c;
                    }
                    closeQuietly(c);
                    created.decrementAndGet();
                }
            }
        }

        void release(Connection c) {
            if (c == null) {
                return;
            }
            if (!closed && usable(c)) {
                synchronized (this) {
                    if (!closed && idle.offer(c)) {
                        return;
                    }
                }
            }
            closeQuietly(c);
            created.decrementAndGet();
        }

        synchronized void closeAll() {
            closed = true;
            Connection c;
            while ((c = idle.poll()) != null) {
                closeQuietly(c);
                created.decrementAndGet();
            }
        }

        private boolean usable(Connection c) {
            try {
                if (c.isClosed()) {
                    return false;
                }
                if (type != Type.SQLITE && type != Type.H2) {
                    return c.isValid(1);
                }
                return true;
            } catch (SQLException e) {
                return false;
            }
        }

        private void closeQuietly(Connection c) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }

    // ------------------------------------------------------------------ schema init

    private void verifyAndInitSchema() throws SQLException, SchemaException {
        Connection c = writerConn;
        exec(c, Ddl.metaStatement(type.name(), prefix));
        String schema = queryMeta(c, "schema_version");
        if (schema == null) {
            for (String table : new String[]{"accounts", "ip_bans", "pending_restore"}) {
                if (tableExists(c, prefix + table)) {
                    throw new SchemaException("unmanaged tables without schema_version");
                }
            }
            for (String stmt : Ddl.restStatements(type.name(), prefix)) {
                exec(c, stmt);
            }
            long now = System.currentTimeMillis();
            c.setAutoCommit(false);
            try {
                insertMeta(c, "schema_version", "1", now);
                insertMeta(c, "schema_updated_at", Long.toString(now), now);
                insertMeta(c, "registration_gate", "0", now);
                c.commit();
            } catch (SQLException e) {
                try {
                    c.rollback();
                } catch (Exception ignored) {
                    // ignore
                }
                try {
                    c.setAutoCommit(true);
                } catch (Exception ignored) {
                    // ignore
                }
                // Another instance may have initialized concurrently: re-read.
                String again = queryMeta(c, "schema_version");
                if (!"1".equals(again)) {
                    throw new SchemaException("concurrent schema initialization failed");
                }
            } finally {
                try {
                    if (!c.getAutoCommit()) {
                        c.setAutoCommit(true);
                    }
                } catch (Exception ignored) {
                    // ignore
                }
            }
            return;
        }
        long version;
        try {
            version = Long.parseLong(schema.trim());
        } catch (NumberFormatException e) {
            throw new SchemaException("invalid schema_version");
        }
        if (version < 1 || version > 1) {
            throw new SchemaException("unsupported schema_version " + version + " (supported 1)");
        }
        for (String table : new String[]{"meta", "accounts", "ip_bans", "pending_restore"}) {
            if (!tableExists(c, prefix + table)) {
                throw new SchemaException("missing table " + prefix + table);
            }
        }
        if (queryMeta(c, "registration_gate") == null) {
            long now = System.currentTimeMillis();
            try {
                insertMeta(c, "registration_gate", "0", now);
            } catch (SQLException e) {
                // unique conflict from concurrent insert is fine
                if (queryMeta(c, "registration_gate") == null) {
                    throw e;
                }
            }
        }
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private void insertMeta(Connection c, String key, String value, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + prefix + "meta (meta_key, meta_value, updated_at) VALUES (?, ?, ?)")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setLong(3, now);
            ps.executeUpdate();
        }
    }

    private String queryMeta(Connection c, String key) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT meta_value FROM " + prefix + "meta WHERE meta_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString(1);
                }
                return null;
            }
        }
    }

    private boolean tableExists(Connection c, String table) throws SQLException {
        String sql;
        switch (type) {
            case SQLITE:
                sql = "SELECT 1 FROM sqlite_master WHERE type='table' AND lower(name) = lower(?)";
                break;
            case H2:
                sql = "SELECT 1 FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC' AND lower(TABLE_NAME) = lower(?)";
                break;
            case MYSQL:
            case MARIADB:
                sql = "SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE() AND lower(table_name) = lower(?)";
                break;
            default:
                sql = "SELECT 1 FROM information_schema.tables WHERE table_schema = current_schema() AND lower(table_name) = lower(?)";
                break;
        }
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Best-effort maintenance: remove expired ip_bans rows (SCHEMA.md §2.3 / §8.3). */
    public int cleanupExpiredIpBans(long now, long windowMs) {
        if (!available) {
            return 0;
        }
        try {
            return write(c -> {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM " + prefix + "ip_bans WHERE (ban_until > 0 AND ban_until <= ?) OR (ban_until = 0 AND first_fail_time > 0 AND first_fail_time + ? <= ?)")) {
                    ps.setLong(1, now);
                    ps.setLong(2, windowMs);
                    ps.setLong(3, now);
                    return ps.executeUpdate();
                }
            });
        } catch (RuntimeException e) {
            LOG.warn("UniLogin: maintenance cleanup failed ({})", e.getClass().getSimpleName());
            return 0;
        }
    }

    public Path gameDir() {
        return gameDir;
    }

    public Config config() {
        return cfg;
    }
}
