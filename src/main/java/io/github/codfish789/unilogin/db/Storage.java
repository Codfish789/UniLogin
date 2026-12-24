package io.github.codfish789.unilogin.db;

import io.github.codfish789.unilogin.util.Log;

import io.github.codfish789.unilogin.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.FailureWindow;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * UniLogin storage layer (SCHEMA.md): one JDBC connection guarded by a single bounded
 * write executor thread, so every read/write is serialized and SQLite never sees
 * concurrent writers. Schema v1 (meta/accounts/ip_bans/pending_restore) is created and
 * validated on open; any schema corruption or transport failure is reported as
 * {@link StorageException} and callers must fail closed.
 *
 * <p>SQL is fully parameterized; the configured table prefix is validated by
 * {@link UniLoginConfig}/{@code ConfigManager} and is the only identifier concatenated.
 * SQLite uses WAL + busy_timeout + synchronous=NORMAL; critical pending_restore writes
 * temporarily switch the write connection to synchronous=FULL.</p>
 */
public final class Storage implements Closeable {

    private static final Log LOG = Log.getLogger("UniLogin");
    public static final int SCHEMA_VERSION = 1;

    public enum Type {
        SQLITE("org.sqlite.JDBC"),
        H2("org.h2.Driver"),
        MYSQL("com.mysql.cj.jdbc.Driver"),
        MARIADB("org.mariadb.jdbc.Driver"),
        POSTGRESQL("org.postgresql.Driver");

        public final String driverClass;

        Type(String driverClass) {
            this.driverClass = driverClass;
        }

        public static Type parse(String s) {
            return Type.valueOf(s);
        }
    }

    private final Type type;
    private final String prefix;
    private final String tMeta;
    private final String tAccounts;
    private final String tIpBans;
    private final String tPending;
    private final Connection conn;
    private final ThreadPoolExecutor executor;
    private final String jdbcUrl;
    private final String driverClass;
    private final int readPoolSize;
    private final LinkedBlockingQueue<Connection> readPool;
    private final ThreadPoolExecutor readExecutor;
    private final Properties readProps;
    private final int sqliteBusyTimeoutMs;
    private final String sqliteSynchronous;
    private final int walAutocheckpointPages;
    private final String sqliteFile;
    private final int drainTimeoutMs;
    private final long callTimeoutMs;
    private volatile boolean closing = false;
    private volatile boolean closed = false;

    private Storage(Type type, String prefix, Connection conn, UniLoginConfig cfg, String sqliteFile,
                    String jdbcUrl, String driverClass) {
        this.type = type;
        this.prefix = prefix;
        this.tMeta = prefix + "meta";
        this.tAccounts = prefix + "accounts";
        this.tIpBans = prefix + "ip_bans";
        this.tPending = prefix + "pending_restore";
        this.conn = conn;
        this.jdbcUrl = jdbcUrl;
        this.driverClass = driverClass;
        this.sqliteBusyTimeoutMs = cfg.storage.sqlite.busyTimeoutMs;
        this.sqliteSynchronous = cfg.storage.sqlite.synchronous;
        this.walAutocheckpointPages = cfg.storage.sqlite.walAutocheckpointPages;
        this.sqliteFile = sqliteFile;
        this.drainTimeoutMs = cfg.storage.shutdownDrainTimeoutMs;
        this.callTimeoutMs = Math.max(1000L, Math.min(60000L, cfg.storage.pool.connectionTimeoutMs));
        final AtomicInteger seq = new AtomicInteger(1);
        this.executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(cfg.storage.writeQueue.capacity),
                new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "UniLogin-Write");
                        t.setDaemon(true);
                        return t;
                    }
                }, new ThreadPoolExecutor.AbortPolicy());
        // Read-only pool (SCHEMA 7.1/8.1): 1..4 dedicated read connections + bounded read executor.
        this.readPoolSize = Math.max(1, Math.min(4, cfg.storage.pool.maximumPoolSize - 1));
        this.readPool = new LinkedBlockingQueue<Connection>(readPoolSize);
        final AtomicInteger rseq = new AtomicInteger(1);
        this.readExecutor = new ThreadPoolExecutor(readPoolSize, readPoolSize, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(256), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "UniLogin-Read-" + rseq.getAndIncrement());
                        t.setDaemon(true);
                        return t;
                    }
                }, new ThreadPoolExecutor.AbortPolicy());
        this.readProps = new Properties();
        if (type != Type.SQLITE && type != Type.H2) {
            this.readProps.setProperty("user", cfg.storage.jdbc.username == null ? "" : cfg.storage.jdbc.username);
            this.readProps.setProperty("password", cfg.storage.jdbc.password == null ? "" : cfg.storage.jdbc.password);
        }
    }

    // ------------------------------------------------------------------
    // Open + schema bootstrap
    // ------------------------------------------------------------------

    public static Storage open(UniLoginConfig cfg, File gameDir) {
        Type type;
        try {
            type = Type.parse(cfg.storage.type);
        } catch (RuntimeException e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "unsupported storage type");
        }
        String prefix = cfg.storage.tablePrefix;
        if (prefix == null || !prefix.matches("^[a-z][a-z0-9_]{0,15}$")) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "invalid table prefix");
        }
        Connection conn = null;
        String sqliteFile = null;
        try {
            Driver driver = loadDriver(type.driverClass);
            Properties props = new Properties();
            String url;
            switch (type) {
                case SQLITE: {
                    File file = new File(gameDir, cfg.storage.sqlite.file).getAbsoluteFile();
                    File dir = file.getParentFile();
                    if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                        throw new StorageException(StorageException.Kind.UNAVAILABLE, "cannot create SQLite directory");
                    }
                    sqliteFile = file.getPath();
                    url = sqliteUrl(sqliteFile);
                    break;
                }
                case H2: {
                    File file = new File(gameDir, cfg.storage.h2.file).getAbsoluteFile();
                    File dir = file.getParentFile();
                    if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
                        throw new StorageException(StorageException.Kind.UNAVAILABLE, "cannot create H2 directory");
                    }
                    url = "jdbc:h2:file:" + file.getPath().replace('\\', '/');
                    break;
                }
                default: {
                    String jdbcUrl = cfg.storage.jdbc.url;
                    if (jdbcUrl == null || jdbcUrl.trim().isEmpty() || cfg.storage.jdbc.username == null
                            || cfg.storage.jdbc.username.isEmpty()) {
                        throw new StorageException(StorageException.Kind.UNAVAILABLE, "JDBC url/username not configured");
                    }
                    url = jdbcUrl;
                    props.setProperty("user", cfg.storage.jdbc.username);
                    props.setProperty("password", cfg.storage.jdbc.password == null ? "" : cfg.storage.jdbc.password);
                    break;
                }
            }
            conn = driver.connect(url, props);
            if (conn == null) {
                throw new StorageException(StorageException.Kind.UNAVAILABLE, "JDBC driver rejected connection");
            }
            conn.setAutoCommit(true);
            Storage storage = new Storage(type, prefix, conn, cfg, sqliteFile, url, type.driverClass);
            storage.initializeDatabase();
            storage.initReadPool();
            return storage;
        } catch (StorageException e) {
            closeQuietly(conn);
            throw e;
        } catch (ClassNotFoundException e) {
            closeQuietly(conn);
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "JDBC driver class not found");
        } catch (SQLException e) {
            closeQuietly(conn);
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "database connection failed: " + e.getClass().getSimpleName());
        } catch (RuntimeException e) {
            closeQuietly(conn);
            if (e instanceof StorageException) {
                throw e;
            }
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "database open failed: " + e.getClass().getSimpleName());
        } catch (Exception e) {
            closeQuietly(conn);
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "database driver error: " + e.getClass().getSimpleName());
        }
    }

    private static volatile java.net.URLClassLoader driverLoader;

    /**
     * Load JDBC drivers in an isolated URLClassLoader rooted at the UniLogin jar when
     * running packaged. Forge 1.7.10's LaunchClassLoader resolves resources from the mod
     * jar but refuses to define {@code org.slf4j} classes for sqlite-jdbc; loading the
     * drivers straight from the jar with the platform/ext loader as parent both fixes
     * that and isolates driver packages from other mods. In dev/test (classes directory)
     * the normal application loader is used.
     */
    private static Driver loadDriver(String className) throws Exception {
        // Minecraft 1.6.4 packaged mode: the dependencies are stored as a nested archive
        // (unilogin-libs.jar) and extracted by BundledLibs at pre-init. Load drivers with an
        // isolated URLClassLoader rooted at that archive (same pattern as the 1.7.10 branch,
        // where LaunchClassLoader refuses to define some driver dependencies).
        java.io.File bundled = io.github.codfish789.unilogin.util.BundledLibs.depsJarFile();
        if (bundled != null && bundled.isFile()) {
            java.net.URLClassLoader dl = driverLoader;
            if (dl == null) {
                synchronized (Storage.class) {
                    dl = driverLoader;
                    if (dl == null) {
                        ClassLoader parent = ClassLoader.getSystemClassLoader().getParent();
                        dl = new java.net.URLClassLoader(new java.net.URL[]{bundled.toURI().toURL()}, parent);
                        driverLoader = dl;
                    }
                }
            }
            try {
                Class<?> cls = Class.forName(className, true, dl);
                return (Driver) cls.newInstance();
            } catch (Throwable t) {
                LOG.error("UniLogin: cannot load bundled JDBC driver {} ({})", className, t.getClass().getSimpleName());
                if (t instanceof Exception) {
                    throw (Exception) t;
                }
                throw new StorageException(StorageException.Kind.UNAVAILABLE,
                        "driver load error: " + t.getClass().getSimpleName());
            }
        }
        java.net.URL loc = Storage.class.getProtectionDomain().getCodeSource().getLocation();
        ClassLoader loader = Storage.class.getClassLoader();
        if (loc != null) {
            String spec = loc.toString();
            if (spec.startsWith("jar:")) {
                for (int bang = spec.indexOf("!/"); bang > 0; bang = spec.indexOf("!/")) {
                    spec = spec.substring(0, bang);
                    if (spec.startsWith("jar:")) {
                        spec = spec.substring(4);
                    }
                }
            }
            java.io.File jarFile = null;
            try {
                if (spec.startsWith("file:")) {
                    jarFile = new java.io.File(new java.net.URI(spec));
                }
            } catch (Exception ignored) {
                jarFile = null;
            }
            if (jarFile != null && jarFile.isFile()) {
                java.net.URLClassLoader dl = driverLoader;
                if (dl == null) {
                    synchronized (Storage.class) {
                        dl = driverLoader;
                        if (dl == null) {
                            ClassLoader parent = ClassLoader.getSystemClassLoader().getParent();
                            dl = new java.net.URLClassLoader(new java.net.URL[]{jarFile.toURI().toURL()}, parent);
                            driverLoader = dl;
                        }
                    }
                }
                loader = dl;
            }
        }
        try {
            Class<?> cls = Class.forName(className, true, loader);
            return (Driver) cls.newInstance();
        } catch (Throwable t) {
            LOG.error("UniLogin: cannot load JDBC driver {} ({})", className, t.getClass().getSimpleName());
            if (t instanceof Exception) {
                throw (Exception) t;
            }
            throw new StorageException(StorageException.Kind.UNAVAILABLE,
                    "driver load error: " + t.getClass().getSimpleName());
        }
    }

    /**
     * SQLite JDBC URL. {@code transaction_mode=IMMEDIATE} makes the driver issue
     * {@code BEGIN IMMEDIATE} when a transaction starts (SCHEMA 7.1), acquiring the write
     * lock up front instead of a deferred lock upgrade; verified by a two-connection probe
     * (a second BEGIN IMMEDIATE gets SQLITE_BUSY once the first connection only did a SELECT).
     */
    static String sqliteUrl(String absPath) {
        return "jdbc:sqlite:" + absPath.replace('\\', '/') + "?transaction_mode=IMMEDIATE";
    }

    private void initializeDatabase() throws SQLException {
        if (type == Type.SQLITE) {
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA busy_timeout = " + sqliteBusyTimeoutMs);
                st.execute("PRAGMA foreign_keys = ON");
                try (ResultSet rs = st.executeQuery("PRAGMA journal_mode = WAL")) {
                    String mode = rs.next() ? rs.getString(1) : null;
                    if (!"wal".equalsIgnoreCase(mode)) {
                        throw new StorageException(StorageException.Kind.UNAVAILABLE, "SQLite WAL could not be enabled");
                    }
                }
                st.execute("PRAGMA synchronous = " + ("FULL".equals(sqliteSynchronous) ? "FULL" : "NORMAL"));
                st.execute("PRAGMA wal_autocheckpoint = " + walAutocheckpointPages);
            }
        } else if (type == Type.H2) {
            try (Statement st = conn.createStatement()) {
                st.execute("SET WRITE_DELAY 0");
            }
        }

        boolean metaExists = tableExists(tMeta);
        if (!metaExists) {
            if (tableExists(tAccounts) || tableExists(tIpBans) || tableExists(tPending)) {
                throw new StorageException(StorageException.Kind.UNAVAILABLE,
                        "schema: unmanaged tables without schema_version");
            }
            applyDdl();
            writeMetaBootstrap();
            loginWelcome();
            LOG.info("UniLogin storage initialized: type={} schemaVersion={} (fresh database)", type, SCHEMA_VERSION);
            return;
        }
        // meta table exists: read schema_version
        String version = readMeta("schema_version");
        if (version == null) {
            if (tableExists(tAccounts) || tableExists(tIpBans) || tableExists(tPending)) {
                throw new StorageException(StorageException.Kind.UNAVAILABLE,
                        "schema: unmanaged tables without schema_version");
            }
            applyDdl();
            writeMetaBootstrap();
            LOG.info("UniLogin storage initialized: type={} schemaVersion={} (fresh database)", type, SCHEMA_VERSION);
            return;
        }
        long v;
        try {
            v = Long.parseLong(version.trim());
        } catch (NumberFormatException e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "schema: invalid schema_version");
        }
        if (v != SCHEMA_VERSION) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE,
                    "schema: schema_version " + v + " is not supported (expected " + SCHEMA_VERSION + ")");
        }
        if (!tableExists(tAccounts) || !tableExists(tIpBans) || !tableExists(tPending)) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "schema: expected tables are missing");
        }
        ensureRegistrationGate();
        LOG.info("UniLogin storage ready: type={} schemaVersion={}", type, SCHEMA_VERSION);
    }

    private void loginWelcome() {
        // placeholder hook kept intentionally empty; kept for symmetry/log readability
    }

    private void writeMetaBootstrap() throws SQLException {
        long now = System.currentTimeMillis();
        boolean ac = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            upsertMeta("schema_version", Integer.toString(SCHEMA_VERSION), now);
            upsertMeta("schema_updated_at", Long.toString(now), now);
            upsertMeta("registration_gate", "0", now);
            conn.commit();
        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException ignored) {
                // ignored
            }
            throw e;
        } finally {
            conn.setAutoCommit(ac);
        }
    }

    private void ensureRegistrationGate() throws SQLException {
        String v = readMeta("registration_gate");
        if (v == null) {
            long now = System.currentTimeMillis();
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO " + tMeta + " (meta_key, meta_value, updated_at) VALUES (?,?,?)")) {
                ps.setString(1, "registration_gate");
                ps.setString(2, "0");
                ps.setLong(3, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                if (!isUniqueViolation(e)) {
                    throw e;
                }
            }
        }
    }

    private void upsertMeta(String key, String value, long now) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE " + tMeta + " SET meta_value=?, updated_at=? WHERE meta_key=?")) {
            ps.setString(1, value);
            ps.setLong(2, now);
            ps.setString(3, key);
            if (ps.executeUpdate() > 0) {
                return;
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO " + tMeta + " (meta_key, meta_value, updated_at) VALUES (?,?,?)")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setLong(3, now);
            ps.executeUpdate();
        }
    }

    private String readMeta(String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT meta_value FROM " + tMeta + " WHERE meta_key=?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private boolean tableExists(String table) {
        try (Statement st = conn.createStatement()) {
            st.executeQuery("SELECT 1 FROM " + table + " WHERE 1=0").close();
            return true;
        } catch (SQLException e) {
            return false;
        }
    }

    private void applyDdl() throws SQLException {
        String resource = "assets/unilogin/sql/" + type.name().toLowerCase(java.util.Locale.ROOT) + ".sql";
        InputStream in = Storage.class.getClassLoader().getResourceAsStream(resource);
        if (in == null) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "bundled DDL missing for " + type);
        }
        String script;
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) {
                bos.write(buf, 0, n);
            }
            script = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "cannot read bundled DDL");
        } finally {
            try {
                in.close();
            } catch (java.io.IOException ignored) {
                // ignored
            }
        }
        if (script.length() > 0 && script.charAt(0) == '\uFEFF') {
            script = script.substring(1);
        }
        script = script.replace("unilogin_", prefix);
        List<String> statements = splitSql(script);
        try (Statement st = conn.createStatement()) {
            for (String sql : statements) {
                st.execute(sql);
            }
        } catch (SQLException e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "schema DDL failed: " + e.getClass().getSimpleName(), e);
        }
    }

    static List<String> splitSql(String script) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < script.length(); i++) {
            char c = script.charAt(i);
            if (quote != 0) {
                cur.append(c);
                if (c == quote) {
                    if (i + 1 < script.length() && script.charAt(i + 1) == quote) {
                        cur.append(script.charAt(++i));
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') {
                quote = c;
                cur.append(c);
            } else if (c == ';') {
                String s = cur.toString().trim();
                if (!s.isEmpty()) {
                    out.add(s);
                }
                cur.setLength(0);
            } else if (c == '-' && i + 1 < script.length() && script.charAt(i + 1) == '-') {
                while (i < script.length() && script.charAt(i) != '\n') {
                    i++;
                }
                cur.append('\n');
            } else {
                cur.append(c);
            }
        }
        String s = cur.toString().trim();
        if (!s.isEmpty()) {
            out.add(s);
        }
        return out;
    }

    public Type getType() {
        return type;
    }

    // ------------------------------------------------------------------
    // Executor plumbing
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // Read-only pool (SCHEMA 7.1 / 8.1)
    // ------------------------------------------------------------------

    /**
     * Open 1..4 dedicated read connections (SQLite: PRAGMA query_only=ON, busy_timeout,
     * WAL reads with wal_autocheckpoint=0; H2/remote: read-only hint) and the bounded read
     * executor. All public read queries go through this pool; the single write connection
     * is never used for reads outside a write transaction.
     */
    private void initReadPool() {
        try {
            for (int i = 0; i < readPoolSize; i++) {
                readPool.add(openReadConnection());
            }
        } catch (Exception e) {
            closeReadPoolQuietly();
            closeQuietly(conn);
            throw new StorageException(StorageException.Kind.UNAVAILABLE,
                    "cannot open read-only connection: " + e.getClass().getSimpleName(), e);
        }
        LOG.info("UniLogin storage read pool ready: {} read-only connection(s) ({})", readPoolSize,
                type == Type.SQLITE ? "query_only=ON, busy_timeout=" + sqliteBusyTimeoutMs + "ms" : "readOnly hint");
    }

    private Connection openReadConnection() throws Exception {
        Driver driver = loadDriver(driverClass);
        Connection rc = driver.connect(jdbcUrl, readProps);
        if (rc == null) {
            throw new SQLException("JDBC driver rejected read connection");
        }
        rc.setAutoCommit(true);
        if (type == Type.SQLITE) {
            try (Statement st = rc.createStatement()) {
                st.execute("PRAGMA busy_timeout = " + sqliteBusyTimeoutMs);
                st.execute("PRAGMA foreign_keys = ON");
                st.execute("PRAGMA query_only = ON");
                st.execute("PRAGMA wal_autocheckpoint = 0");
            }
        } else {
            try {
                rc.setReadOnly(true);
            } catch (SQLException ignored) {
                // driver does not support the hint; pool still isolates reads by routing
            }
        }
        return rc;
    }

    /** Borrow a pooled read-only connection; package-private for the read-only enforcement test. */
    Connection borrowReadConnection() {
        try {
            Connection rc = readPool.poll(callTimeoutMs, TimeUnit.MILLISECONDS);
            if (rc == null) {
                throw new StorageException(StorageException.Kind.UNAVAILABLE, "read connection pool exhausted");
            }
            if (rc.isClosed()) {
                closeQuietly(rc);
                rc = openReadConnection();
            }
            return rc;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "interrupted waiting for read connection");
        } catch (StorageException e) {
            throw e;
        } catch (Exception e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE,
                    "cannot acquire read connection: " + e.getClass().getSimpleName(), e);
        }
    }

    /** Return a borrowed read connection to the pool (closes it if storage is shutting down). */
    void releaseReadConnection(Connection rc) {
        if (rc == null) {
            return;
        }
        if (closing || closed) {
            closeQuietly(rc);
            return;
        }
        try {
            if (rc.isClosed() || !readPool.offer(rc)) {
                closeQuietly(rc);
            }
        } catch (SQLException e) {
            closeQuietly(rc);
        }
    }

    private interface SqlReadBody<T> {
        T run(Connection c) throws SQLException;
    }

    /** Run a read on the bounded read-only executor/connection pool. */
    private <T> T callRead(final SqlReadBody<T> body) {
        if (closing || closed) {
            throw new StorageException(StorageException.Kind.CLOSED, "storage closed");
        }
        Future<T> future;
        try {
            future = readExecutor.submit(new Callable<T>() {
                @Override
                public T call() throws Exception {
                    Connection rc = borrowReadConnection();
                    try {
                        return body.run(rc);
                    } finally {
                        releaseReadConnection(rc);
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "storage read queue full");
        }
        try {
            return future.get(callTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(false);
            throw new StorageException(StorageException.Kind.UNAVAILABLE,
                    "read operation timed out after " + callTimeoutMs + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "read operation interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof StorageException) {
                throw (StorageException) cause;
            }
            if (cause instanceof SQLException) {
                throw classify((SQLException) cause);
            }
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new StorageException(StorageException.Kind.GENERIC, "read operation failed", cause);
        }
    }

    private void closeReadPoolQuietly() {
        Connection c;
        while ((c = readPool.poll()) != null) {
            closeQuietly(c);
        }
        try {
            readExecutor.shutdownNow();
        } catch (RuntimeException ignored) {
            // ignored
        }
    }

    private <T> T call(final Callable<T> task) {
        if (closing || closed) {
            throw new StorageException(StorageException.Kind.CLOSED, "storage closed");
        }
        Future<T> future;
        try {
            future = executor.submit(task);
        } catch (RejectedExecutionException e) {
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "storage write queue full");
        }
        try {
            return future.get(callTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(false);
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "storage operation timed out after " + callTimeoutMs + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException(StorageException.Kind.UNAVAILABLE, "storage operation interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof StorageException) {
                throw (StorageException) cause;
            }
            if (cause instanceof SQLException) {
                throw new StorageException(StorageException.Kind.UNAVAILABLE,
                        "storage operation failed: " + cause.getClass().getSimpleName(), cause);
            }
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new StorageException(StorageException.Kind.GENERIC, "storage operation failed", cause);
        }
    }

    private interface SqlBody<T> {
        T run() throws SQLException;
    }

    /**
     * Run a write transaction on the single write connection. SQLite uses the JDBC URL's
     * transaction_mode=IMMEDIATE (BEGIN IMMEDIATE) together with serialized execution on
     * the UniLogin-Write thread; remote backends rely on FOR UPDATE row locks + the gate.
     */
    private <T> T inTx(SqlBody<T> body) {
        try {
            boolean ac = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                T r = body.run();
                conn.commit();
                return r;
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                    // ignored
                }
                throw e;
            } catch (RuntimeException e) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                    // ignored
                }
                throw e;
            } finally {
                try {
                    conn.setAutoCommit(ac);
                } catch (SQLException ignored) {
                    // ignored
                }
            }
        } catch (SQLException e) {
            throw classify(e);
        }
    }

    private StorageException classify(SQLException e) {
        if (isUniqueViolation(e)) {
            return new StorageException(StorageException.Kind.DUPLICATE, "unique constraint violation", e);
        }
        return new StorageException(StorageException.Kind.UNAVAILABLE,
                "storage operation failed: " + e.getClass().getSimpleName(), e);
    }

    private static boolean isUniqueViolation(SQLException e) {
        String state = e.getSQLState();
        if (state != null && state.startsWith("23")) {
            return true;
        }
        int code = e.getErrorCode();
        if (code == 1062 || code == 23505 || code == 19) {
            return true;
        }
        String msg = e.getMessage();
        return msg != null && (msg.contains("UNIQUE constraint failed") || msg.contains("Duplicate entry")
                || msg.contains("unique constraint") || msg.contains("Unique index or primary key violation"));
    }

    private String forUpdate() {
        return type == Type.SQLITE ? "" : " FOR UPDATE";
    }

    // ------------------------------------------------------------------
    // Row mappers
    // ------------------------------------------------------------------

    private static long lng(ResultSet rs, String col) throws SQLException {
        return rs.getLong(col);
    }

    private Records.Account mapAccount(ResultSet rs) throws SQLException {
        Records.Account a = new Records.Account();
        a.id = rs.getLong("id");
        a.usernameLower = rs.getString("username_lower");
        a.usernameCanonical = rs.getString("username_canonical");
        a.uuid = rs.getString("uuid");
        a.offlineUuid = rs.getString("offline_uuid");
        a.authSource = rs.getString("auth_source");
        a.passwordHash = rs.getString("password_hash");
        a.registerIp = rs.getString("register_ip");
        a.lastLoginIp = rs.getString("last_login_ip");
        a.registerTime = rs.getLong("register_time");
        a.lastLoginTime = rs.getLong("last_login_time");
        a.passwordUpdatedAt = rs.getLong("password_updated_at");
        a.failedAttempts = rs.getInt("failed_attempts");
        a.firstFailTime = rs.getLong("first_fail_time");
        a.banUntil = rs.getLong("ban_until");
        a.sessionIp = rs.getString("session_ip");
        a.sessionExpireTime = rs.getLong("session_expire_time");
        a.sessionEpoch = rs.getLong("session_epoch");
        a.updatedAt = rs.getLong("updated_at");
        return a;
    }

    private static final String ACCOUNT_COLS = "id, username_lower, username_canonical, uuid, offline_uuid, "
            + "auth_source, password_hash, register_ip, last_login_ip, register_time, last_login_time, "
            + "password_updated_at, failed_attempts, first_fail_time, ban_until, session_ip, "
            + "session_expire_time, session_epoch, updated_at";

    private Records.Account selectAccount(boolean forUpdate, String where, Object... args) throws SQLException {
        return selectAccountOn(conn, forUpdate, where, args);
    }

    private Records.Account selectAccountOn(Connection c, boolean forUpdate, String where, Object... args) throws SQLException {
        String sql = "SELECT " + ACCOUNT_COLS + " FROM " + tAccounts + " WHERE " + where
                + (forUpdate ? forUpdate() : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        }
    }

    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object a = args[i];
            if (a == null) {
                ps.setNull(i + 1, java.sql.Types.VARCHAR);
            } else if (a instanceof Long) {
                ps.setLong(i + 1, (Long) a);
            } else if (a instanceof Integer) {
                ps.setInt(i + 1, (Integer) a);
            } else {
                ps.setString(i + 1, a.toString());
            }
        }
    }

    // ------------------------------------------------------------------
    // Reads
    // ------------------------------------------------------------------

    public Records.Account findAccountByUsernameLower(final String lower) {
        return callRead(new SqlReadBody<Records.Account>() {
            @Override
            public Records.Account run(Connection c) throws SQLException {
                return selectAccountOn(c, false, "username_lower = ?", lower);
            }
        });
    }

    public Records.Account findAccountByUuid(final String uuid) {
        return callRead(new SqlReadBody<Records.Account>() {
            @Override
            public Records.Account run(Connection c) throws SQLException {
                return selectAccountOn(c, false, "uuid = ?", uuid);
            }
        });
    }

    public Records.Account findAccountById(final long id) {
        return callRead(new SqlReadBody<Records.Account>() {
            @Override
            public Records.Account run(Connection c) throws SQLException {
                return selectAccountOn(c, false, "id = ?", id);
            }
        });
    }

    public boolean isRegistered(final String lower) {
        return callRead(new SqlReadBody<Boolean>() {
            @Override
            public Boolean run(Connection c) throws SQLException {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT 1 FROM " + tAccounts + " WHERE username_lower=?")) {
                    ps.setString(1, lower);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next();
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Registration / login success / password
    // ------------------------------------------------------------------

    public Records.Account register(final Records.Registration r) {
        return call(new Callable<Records.Account>() {
            @Override
            public Records.Account call() throws Exception {
                return doRegister(r);
            }
        });
    }

    private Records.Account doRegister(Records.Registration r) throws SQLException {
        if (type != Type.SQLITE) {
            // cross-JVM registration gate lock (SCHEMA 7.1)
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT meta_value FROM " + tMeta + " WHERE meta_key='registration_gate'" + forUpdate())) {
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                }
            }
        }
        try {
            return inTx(new SqlBody<Records.Account>() {
                @Override
                public Records.Account run() throws SQLException {
                    if (selectAccount(false, "username_lower = ?", r.usernameLower) != null) {
                        throw new StorageException(StorageException.Kind.DUPLICATE, "username already registered");
                    }
                    if (r.uuid != null) {
                        Records.Account byUuid = selectAccount(false, "uuid = ?", r.uuid);
                        if (byUuid != null) {
                            throw new StorageException(StorageException.Kind.DUPLICATE, "uuid already bound");
                        }
                    }
                    if (r.offlineUuid != null) {
                        Records.Account byOff = selectAccount(false, "offline_uuid = ?", r.offlineUuid);
                        if (byOff != null) {
                            throw new StorageException(StorageException.Kind.DUPLICATE, "offline uuid already used");
                        }
                    }
                    if (r.selfRegistration && r.enforceIpLimit && !r.ipWhitelisted && r.maxPerIp > 0) {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "SELECT COUNT(*) FROM " + tAccounts
                                        + " WHERE register_ip = ? AND auth_source IN ('OFFLINE','UNKNOWN')")) {
                            ps.setString(1, r.registerIp);
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next() && rs.getInt(1) >= r.maxPerIp) {
                                    throw new StorageException(StorageException.Kind.IP_LIMIT,
                                            "per-IP registration limit reached");
                                }
                            }
                        }
                    }
                    String sql = "INSERT INTO " + tAccounts + " (username_lower, username_canonical, uuid, "
                            + "offline_uuid, auth_source, password_hash, register_ip, last_login_ip, register_time, "
                            + "last_login_time, password_updated_at, failed_attempts, first_fail_time, ban_until, "
                            + "session_ip, session_expire_time, session_epoch, updated_at) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?,?,0,0,0,?,?,?,?)";
                    long id;
                    try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                        ps.setString(1, r.usernameLower);
                        ps.setString(2, r.usernameCanonical);
                        ps.setString(3, r.uuid);
                        ps.setString(4, r.offlineUuid);
                        ps.setString(5, r.authSource);
                        ps.setString(6, r.passwordHash);
                        ps.setString(7, r.registerIp);
                        ps.setString(8, r.autoLogin ? r.registerIp : null);
                        ps.setLong(9, r.now);
                        ps.setLong(10, r.autoLogin ? r.now : 0L);
                        ps.setLong(11, r.passwordHash != null ? r.now : 0L);
                        ps.setString(12, r.autoLogin ? r.sessionIp : null);
                        ps.setLong(13, r.autoLogin ? r.sessionExpireTime : 0L);
                        ps.setLong(14, r.autoLogin ? 1L : 0L);
                        ps.setLong(15, r.now);
                        ps.executeUpdate();
                        try (ResultSet keys = ps.getGeneratedKeys()) {
                            if (!keys.next()) {
                                throw new SQLException("no generated account id");
                            }
                            id = keys.getLong(1);
                        }
                    }
                    Records.Account created = selectAccount(false, "id = ?", id);
                    if (created == null) {
                        throw new SQLException("inserted account not found");
                    }
                    // backfill pending_restore.account_id for this connection's player key
                    String playerKey = r.uuid != null ? r.uuid : r.offlineUuid;
                    if (playerKey != null) {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "UPDATE " + tPending + " SET account_id = ?, updated_at = ? "
                                        + "WHERE player_key = ? AND account_id IS NULL")) {
                            ps.setLong(1, id);
                            ps.setLong(2, r.now);
                            ps.setString(3, playerKey);
                            ps.executeUpdate();
                        }
                    }
                    return created;
                }
            });
        } catch (StorageException e) {
            if (e.kind == StorageException.Kind.DUPLICATE) {
                // map unique conflicts to a stable kind for callers
                throw e;
            }
            throw e;
        }
    }

    public Records.Account recordLoginSuccess(final Records.LoginUpdate u) {
        return call(new Callable<Records.Account>() {
            @Override
            public Records.Account call() throws Exception {
                return doLoginSuccess(u);
            }
        });
    }

    private Records.Account doLoginSuccess(Records.LoginUpdate u) throws SQLException {
        return inTx(new SqlBody<Records.Account>() {
            @Override
            public Records.Account run() throws SQLException {
                Records.Account row = selectAccount(true, "id = ?", u.accountId);
                if (row == null) {
                    throw new StorageException(StorageException.Kind.NOT_FOUND, "account not found");
                }
                if (u.expectedPasswordHash != null && !u.expectedPasswordHash.equals(row.passwordHash)) {
                    throw new StorageException(StorageException.Kind.CREDENTIALS_CHANGED, "password hash changed");
                }
                if (row.banUntil > u.now) {
                    throw new StorageException(StorageException.Kind.BANNED, "account temporarily banned", row.banUntil, null);
                }
                if (u.newUsernameLower != null) {
                    Records.Account other = selectAccount(false, "username_lower = ?", u.newUsernameLower);
                    if (other != null && other.id != row.id) {
                        throw new StorageException(StorageException.Kind.DUPLICATE, "new username already in use");
                    }
                }
                StringBuilder sql = new StringBuilder("UPDATE ").append(tAccounts).append(" SET ");
                List<Object> args = new ArrayList<Object>();
                sql.append("last_login_time = ?, last_login_ip = ?, failed_attempts = 0, first_fail_time = 0, ");
                sql.append("ban_until = 0, session_ip = ?, session_expire_time = ?, ");
                sql.append("session_epoch = session_epoch + 1, updated_at = ?");
                args.add(u.now);
                args.add(u.loginIp);
                args.add(u.sessionIp);
                args.add(u.sessionExpireTime);
                args.add(u.now);
                if (u.newPasswordHash != null) {
                    sql.append(", password_hash = ?, password_updated_at = ?");
                    args.add(u.newPasswordHash);
                    args.add(u.now);
                }
                if (u.newUsernameLower != null) {
                    sql.append(", username_lower = ?, username_canonical = ?, offline_uuid = ?");
                    args.add(u.newUsernameLower);
                    args.add(u.newUsernameCanonical);
                    args.add(u.newOfflineUuid);
                }
                if (u.newAuthSource != null) {
                    sql.append(", auth_source = ?");
                    args.add(u.newAuthSource);
                }
                sql.append(" WHERE id = ?");
                args.add(u.accountId);
                try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                    bind(ps, args.toArray());
                    ps.executeUpdate();
                }
                Records.Account updated = selectAccount(false, "id = ?", u.accountId);
                if (updated == null) {
                    throw new StorageException(StorageException.Kind.NOT_FOUND, "account disappeared");
                }
                return updated;
            }
        });
    }

    /**
     * Apply one password failure atomically across the account row (if any) and the
     * ip_bans row (only when the caller determined IP counting is allowed).
     *
     * @param accountId           account id, or 0 when the account does not exist
     * @param accountEnabled      bans.account.enabled
     * @param ipEnabled           bans.ip.enabled AND effective IP is confirmed/allowed
     * @param ip                  effective IP for IP counting, or null to disable IP counting
     */
    public Records.FailureOutcome recordLoginFailure(final long accountId, final boolean accountEnabled,
                                                     final boolean ipEnabled, final String ip,
                                                     final long now, final int accountThreshold,
                                                     final long accountWindowMs, final long accountBanMs,
                                                     final int ipThreshold, final long ipWindowMs,
                                                     final long ipBanMs) {
        return call(new Callable<Records.FailureOutcome>() {
            @Override
            public Records.FailureOutcome call() throws Exception {
                return inTx(new SqlBody<Records.FailureOutcome>() {
                    @Override
                    public Records.FailureOutcome run() throws SQLException {
                        Records.FailureOutcome out = new Records.FailureOutcome();
                        if (accountId > 0 && accountEnabled) {
                            Records.Account row = selectAccount(true, "id = ?", accountId);
                            if (row != null) {
                                if (row.banUntil > now) {
                                    out.accountBanned = true;
                                    out.accountBanUntil = row.banUntil;
                                    out.accountFailedAttempts = row.failedAttempts;
                                } else {
                                    FailureWindow.Result r = FailureWindow.nextFailure(row.failedAttempts,
                                            row.firstFailTime, row.banUntil, now, accountWindowMs,
                                            accountThreshold, accountBanMs);
                                    boolean newlyBanned = r.banUntil > now;
                                    out.accountBanUntil = r.banUntil;
                                    out.accountFailedAttempts = r.failedAttempts;
                                    out.accountBanned = newlyBanned;
                                    if (newlyBanned) {
                                        try (PreparedStatement ps = conn.prepareStatement(
                                                "UPDATE " + tAccounts + " SET failed_attempts=?, first_fail_time=?, "
                                                        + "ban_until=?, session_ip=NULL, session_expire_time=0, "
                                                        + "session_epoch=session_epoch+1, updated_at=? WHERE id=?")) {
                                            bind(ps, r.failedAttempts, r.firstFailTime, r.banUntil, now, accountId);
                                            ps.executeUpdate();
                                        }
                                    } else {
                                        try (PreparedStatement ps = conn.prepareStatement(
                                                "UPDATE " + tAccounts + " SET failed_attempts=?, first_fail_time=?, "
                                                        + "ban_until=?, updated_at=? WHERE id=?")) {
                                            bind(ps, r.failedAttempts, r.firstFailTime, r.banUntil, now, accountId);
                                            ps.executeUpdate();
                                        }
                                    }
                                }
                            }
                        }
                        if (ipEnabled && ip != null) {
                            Records.IpBan row = selectIpBan(ip, true);
                            FailureWindow.Result r;
                            if (row == null) {
                                r = FailureWindow.nextFailure(0, 0L, 0L, now, ipWindowMs, ipThreshold, ipBanMs);
                                out.ipFailedAttempts = r.failedAttempts;
                                out.ipBanned = r.banUntil > now;
                                out.ipBanUntil = r.banUntil;
                                try (PreparedStatement ps = conn.prepareStatement(
                                        "INSERT INTO " + tIpBans + " (ip_address, failed_attempts, first_fail_time, "
                                                + "ban_until, updated_at) VALUES (?,?,?,?,?)")) {
                                    bind(ps, ip, r.failedAttempts, r.firstFailTime, r.banUntil, now);
                                    ps.executeUpdate();
                                }
                            } else {
                                r = FailureWindow.nextFailure(row.failedAttempts, row.firstFailTime, row.banUntil,
                                        now, ipWindowMs, ipThreshold, ipBanMs);
                                out.ipFailedAttempts = r.failedAttempts;
                                out.ipBanned = r.banUntil > now;
                                out.ipBanUntil = r.banUntil;
                                try (PreparedStatement ps = conn.prepareStatement(
                                        "UPDATE " + tIpBans + " SET failed_attempts=?, first_fail_time=?, "
                                                + "ban_until=?, updated_at=? WHERE ip_address=?")) {
                                    bind(ps, r.failedAttempts, r.firstFailTime, r.banUntil, now, ip);
                                    ps.executeUpdate();
                                }
                            }
                        }
                        return out;
                    }
                });
            }
        });
    }

    private Records.IpBan selectIpBan(String ip, boolean forUpdate) throws SQLException {
        return selectIpBanOn(conn, ip, forUpdate);
    }

    private Records.IpBan selectIpBanOn(Connection c, String ip, boolean forUpdate) throws SQLException {
        String sql = "SELECT ip_address, failed_attempts, first_fail_time, ban_until, updated_at FROM " + tIpBans
                + " WHERE ip_address = ?" + (forUpdate ? forUpdate() : "");
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Records.IpBan b = new Records.IpBan();
                b.ipAddress = rs.getString(1);
                b.failedAttempts = rs.getInt(2);
                b.firstFailTime = rs.getLong(3);
                b.banUntil = rs.getLong(4);
                b.updatedAt = rs.getLong(5);
                return b;
            }
        }
    }

    /** Self-service or admin password change. expectedOldHash null for admin (no old-password check). */
    public Records.Account changePassword(final long accountId, final String expectedOldHash,
                                          final String newHash, final long now, final boolean admin) {
        return call(new Callable<Records.Account>() {
            @Override
            public Records.Account call() throws Exception {
                return inTx(new SqlBody<Records.Account>() {
                    @Override
                    public Records.Account run() throws SQLException {
                        Records.Account row = selectAccount(true, "id = ?", accountId);
                        if (row == null) {
                            throw new StorageException(StorageException.Kind.NOT_FOUND, "account not found");
                        }
                        if (expectedOldHash != null && !expectedOldHash.equals(row.passwordHash)) {
                            throw new StorageException(StorageException.Kind.CREDENTIALS_CHANGED, "old password changed");
                        }
                        String sql = "UPDATE " + tAccounts + " SET password_hash=?, password_updated_at=?, "
                                + "session_ip=NULL, session_expire_time=0, session_epoch=session_epoch+1, updated_at=?"
                                + (admin ? ", failed_attempts=0, first_fail_time=0, ban_until=0" : "")
                                + " WHERE id=?";
                        try (PreparedStatement ps = conn.prepareStatement(sql)) {
                            bind(ps, newHash, now, now, accountId);
                            ps.executeUpdate();
                        }
                        return selectAccount(false, "id = ?", accountId);
                    }
                });
            }
        });
    }

    public Records.Account logout(final long accountId, final long now) {
        return call(new Callable<Records.Account>() {
            @Override
            public Records.Account call() throws Exception {
                return inTx(new SqlBody<Records.Account>() {
                    @Override
                    public Records.Account run() throws SQLException {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "UPDATE " + tAccounts + " SET session_ip=NULL, session_expire_time=0, "
                                        + "session_epoch=session_epoch+1, updated_at=? WHERE id=?")) {
                            bind(ps, now, accountId);
                            ps.executeUpdate();
                        }
                        return selectAccount(false, "id = ?", accountId);
                    }
                });
            }
        });
    }

    public boolean unbanAccount(final long accountId, final long now) {
        return call(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE " + tAccounts + " SET failed_attempts=0, first_fail_time=0, ban_until=0, "
                                + "updated_at=? WHERE id=?")) {
                    bind(ps, now, accountId);
                    return ps.executeUpdate() > 0;
                }
            }
        });
    }

    public Records.IpBan findIpBan(final String ip) {
        return callRead(new SqlReadBody<Records.IpBan>() {
            @Override
            public Records.IpBan run(Connection c) throws SQLException {
                return selectIpBanOn(c, ip, false);
            }
        });
    }

    public boolean unbanIp(final String ip, final long now) {
        return call(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM " + tIpBans + " WHERE ip_address=?")) {
                    ps.setString(1, ip);
                    return ps.executeUpdate() > 0;
                }
            }
        });
    }

    public boolean deleteAccount(final long accountId) {
        return call(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM " + tAccounts + " WHERE id=?")) {
                    ps.setLong(1, accountId);
                    return ps.executeUpdate() > 0;
                }
            }
        });
    }

    /**
     * Bind/upgrade an account to a non-offline UUID and PREMIUM_VERIFIED, clearing IP
     * sessions and bumping session_epoch. Used by admin binduuid/migrate.
     */
    public Records.Account adminBindUuid(final long accountId, final String uuid, final long now) {
        return call(new Callable<Records.Account>() {
            @Override
            public Records.Account call() throws Exception {
                return inTx(new SqlBody<Records.Account>() {
                    @Override
                    public Records.Account run() throws SQLException {
                        Records.Account row = selectAccount(true, "id = ?", accountId);
                        if (row == null) {
                            throw new StorageException(StorageException.Kind.NOT_FOUND, "account not found");
                        }
                        if (row.uuid != null && row.uuid.equalsIgnoreCase(uuid)) {
                            return row; // idempotent
                        }
                        if (row.uuid != null) {
                            throw new StorageException(StorageException.Kind.UUID_ALREADY_BOUND, "account already bound");
                        }
                        Records.Account other = selectAccount(false, "uuid = ?", uuid);
                        if (other != null && other.id != row.id) {
                            throw new StorageException(StorageException.Kind.UUID_IN_USE, "uuid in use");
                        }
                        try (PreparedStatement ps = conn.prepareStatement(
                                "UPDATE " + tAccounts + " SET uuid=?, auth_source='PREMIUM_VERIFIED', session_ip=NULL, "
                                        + "session_expire_time=0, session_epoch=session_epoch+1, updated_at=? WHERE id=?")) {
                            bind(ps, uuid, now, accountId);
                            ps.executeUpdate();
                        } catch (SQLException e) {
                            if (isUniqueViolation(e)) {
                                throw new StorageException(StorageException.Kind.UUID_IN_USE, "uuid in use", e);
                            }
                            throw e;
                        }
                        return selectAccount(false, "id = ?", accountId);
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------
    // pending_restore
    // ------------------------------------------------------------------

    private Records.PendingRestore mapPending(ResultSet rs) throws SQLException {
        Records.PendingRestore p = new Records.PendingRestore();
        p.playerKey = rs.getString("player_key");
        long aid = rs.getLong("account_id");
        p.accountId = rs.wasNull() ? null : aid;
        p.dimension = rs.getString("dimension");
        p.posX = rs.getDouble("pos_x");
        p.posY = rs.getDouble("pos_y");
        p.posZ = rs.getDouble("pos_z");
        p.yaw = rs.getFloat("yaw");
        p.pitch = rs.getFloat("pitch");
        p.inventoryBackup = rs.getBytes("inventory_backup");
        p.backupFormat = rs.getString("backup_format");
        p.backupSha256 = rs.getString("backup_sha256");
        p.createdAt = rs.getLong("created_at");
        p.updatedAt = rs.getLong("updated_at");
        return p;
    }

    public Records.PendingRestore findPendingRestore(final String playerKey) {
        return callRead(new SqlReadBody<Records.PendingRestore>() {
            @Override
            public Records.PendingRestore run(Connection c) throws SQLException {
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT * FROM " + tPending + " WHERE player_key=?")) {
                    ps.setString(1, playerKey);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? mapPending(rs) : null;
                    }
                }
            }
        });
    }

    /**
     * Persist a pending_restore snapshot. If a row already exists for the player key it is
     * NOT overwritten (existing row is authoritative); only a NULL account_id is backfilled.
     * SQLite: the transaction runs with synchronous=FULL on the write connection, then the
     * previous synchronous level is restored.
     *
     * @return true when a new row was inserted, false when an existing row was kept.
     */
    public boolean insertPendingRestore(final Records.PendingRestore p) {
        return call(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                boolean sqliteFull = false;
                try {
                    if (type == Type.SQLITE) {
                        try (Statement st = conn.createStatement()) {
                            st.execute("PRAGMA synchronous=FULL");
                        }
                        sqliteFull = true;
                    }
                    final boolean[] inserted = new boolean[1];
                    inTx(new SqlBody<Boolean>() {
                        @Override
                        public Boolean run() throws SQLException {
                            Records.PendingRestore existing = null;
                            try (PreparedStatement ps = conn.prepareStatement(
                                    "SELECT * FROM " + tPending + " WHERE player_key=?" + (type == Type.SQLITE ? "" : " FOR UPDATE"))) {
                                ps.setString(1, p.playerKey);
                                try (ResultSet rs = ps.executeQuery()) {
                                    if (rs.next()) {
                                        existing = mapPending(rs);
                                    }
                                }
                            }
                            if (existing != null) {
                                if (existing.accountId == null && p.accountId != null) {
                                    try (PreparedStatement ps = conn.prepareStatement(
                                            "UPDATE " + tPending + " SET account_id=?, updated_at=? WHERE player_key=?")) {
                                        bind(ps, p.accountId, p.updatedAt, p.playerKey);
                                        ps.executeUpdate();
                                    }
                                }
                                inserted[0] = false;
                                return false;
                            }
                            try (PreparedStatement ps = conn.prepareStatement(
                                    "INSERT INTO " + tPending + " (player_key, account_id, dimension, pos_x, pos_y, "
                                            + "pos_z, yaw, pitch, inventory_backup, backup_format, backup_sha256, "
                                            + "created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                                ps.setString(1, p.playerKey);
                                if (p.accountId == null) {
                                    ps.setNull(2, java.sql.Types.BIGINT);
                                } else {
                                    ps.setLong(2, p.accountId);
                                }
                                ps.setString(3, p.dimension);
                                ps.setDouble(4, p.posX);
                                ps.setDouble(5, p.posY);
                                ps.setDouble(6, p.posZ);
                                ps.setFloat(7, p.yaw);
                                ps.setFloat(8, p.pitch);
                                if (p.inventoryBackup == null) {
                                    ps.setNull(9, java.sql.Types.BLOB);
                                } else {
                                    ps.setBytes(9, p.inventoryBackup);
                                }
                                ps.setString(10, p.backupFormat);
                                ps.setString(11, p.backupSha256);
                                ps.setLong(12, p.createdAt);
                                ps.setLong(13, p.updatedAt);
                                ps.executeUpdate();
                            }
                            inserted[0] = true;
                            return true;
                        }
                    });
                    return inserted[0];
                } finally {
                    if (sqliteFull) {
                        try (Statement st = conn.createStatement()) {
                            st.execute("PRAGMA synchronous=" + ("FULL".equals(sqliteSynchronous) ? "FULL" : "NORMAL"));
                        } catch (SQLException e) {
                            // if we cannot restore, mark connection unusable rather than silently change durability
                            LOG.error("UniLogin: failed to restore SQLite synchronous mode ({}); closing storage",
                                    e.getClass().getSimpleName());
                            closing = true;
                        }
                    }
                }
            }
        });
    }

    public boolean deletePendingRestore(final String playerKey) {
        return call(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM " + tPending + " WHERE player_key=?")) {
                    ps.setString(1, playerKey);
                    return ps.executeUpdate() > 0;
                }
            }
        });
    }

    public boolean backfillPendingAccount(final String playerKey, final long accountId, final long now) {
        return call(new Callable<Boolean>() {
            @Override
            public Boolean call() throws Exception {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE " + tPending + " SET account_id=?, updated_at=? WHERE player_key=? AND account_id IS NULL")) {
                    bind(ps, accountId, now, playerKey);
                    return ps.executeUpdate() > 0;
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Purge / maintenance
    // ------------------------------------------------------------------

    public Records.PurgeResult purge(final int days, final Set<String> onlineLower, final long now) {
        return call(new Callable<Records.PurgeResult>() {
            @Override
            public Records.PurgeResult call() throws Exception {
                Records.PurgeResult result = new Records.PurgeResult();
                long cutoff = now - days * 86_400_000L;
                int batch = 500;
                try {
                    while (true) {
                        List<Long> ids = new ArrayList<Long>();
                        StringBuilder sql = new StringBuilder("SELECT id, username_lower FROM ").append(tAccounts)
                                .append(" WHERE COALESCE(NULLIF(last_login_time,0), register_time) < ? AND ban_until <= ?");
                        List<Object> args = new ArrayList<Object>();
                        args.add(cutoff);
                        args.add(now);
                        if (onlineLower != null && !onlineLower.isEmpty()) {
                            sql.append(" AND username_lower NOT IN (");
                            int i = 0;
                            for (String name : onlineLower) {
                                if (i++ > 0) {
                                    sql.append(',');
                                }
                                sql.append('?');
                                args.add(name);
                            }
                            sql.append(')');
                        }
                        sql.append(" LIMIT ").append(batch);
                        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                            bind(ps, args.toArray());
                            try (ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    ids.add(rs.getLong(1));
                                }
                            }
                        }
                        if (ids.isEmpty()) {
                            break;
                        }
                        final List<Long> batchIds = ids;
                        final long[] counts = new long[2];
                        inTx(new SqlBody<Void>() {
                            @Override
                            public Void run() throws SQLException {
                                String in = placeholders(batchIds.size());
                                try (PreparedStatement ps = conn.prepareStatement(
                                        "DELETE FROM " + tPending + " WHERE account_id IN (" + in + ") OR updated_at < ?")) {
                                    int idx = 1;
                                    for (Long id : batchIds) {
                                        ps.setLong(idx++, id);
                                    }
                                    ps.setLong(idx, cutoff);
                                    counts[1] = ps.executeUpdate();
                                }
                                try (PreparedStatement ps = conn.prepareStatement(
                                        "DELETE FROM " + tAccounts + " WHERE id IN (" + in + ")")) {
                                    int idx = 1;
                                    for (Long id : batchIds) {
                                        ps.setLong(idx++, id);
                                    }
                                    counts[0] = ps.executeUpdate();
                                }
                                return null;
                            }
                        });
                        result.accountsDeleted += (int) counts[0];
                        result.restoresDeleted += (int) counts[1];
                        if (batchIds.size() < batch) {
                            break;
                        }
                    }
                } catch (StorageException e) {
                    result.partial = true;
                    throw new PurgePartialException(result, e);
                }
                return result;
            }
        });
    }

    /** Carries partial purge counts when a later batch fails. */
    public static final class PurgePartialException extends RuntimeException {
        public final Records.PurgeResult partial;

        PurgePartialException(Records.PurgeResult partial, StorageException cause) {
            super(cause.getMessage(), cause);
            this.partial = partial;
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

    public int maintenance(final long now, final long windowMs) {
        return call(new Callable<Integer>() {
            @Override
            public Integer call() throws Exception {
                try (PreparedStatement ps = conn.prepareStatement(
                        "DELETE FROM " + tIpBans + " WHERE (ban_until > 0 AND ban_until <= ?) "
                                + "OR (ban_until = 0 AND first_fail_time > 0 AND first_fail_time + ? <= ?)")) {
                    bind(ps, now, windowMs, now);
                    return ps.executeUpdate();
                }
            }
        });
    }

    // ------------------------------------------------------------------
    // Shutdown
    // ------------------------------------------------------------------

    /**
     * Drain already-submitted tasks (bounded by shutdownDrainTimeoutMs), checkpoint SQLite
     * WAL with TRUNCATE, then close the connection. Never throws to the server thread.
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closing = true;
        try {
            // 1) stop and drain the read-only side first, then close its connections
            readExecutor.shutdown();
            try {
                if (!readExecutor.awaitTermination(drainTimeoutMs, TimeUnit.MILLISECONDS)) {
                    LOG.warn("UniLogin storage: read pool drain timed out; closing read connections");
                }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            closeReadPoolQuietly();
            // 2) drain submitted writes, checkpoint WAL (TRUNCATE), then close the write connection
            executor.shutdown();
            boolean drained = executor.awaitTermination(drainTimeoutMs, TimeUnit.MILLISECONDS);
            if (!drained) {
                LOG.error("UniLogin storage: drain timed out after {} ms with {} queued task(s)",
                        drainTimeoutMs, executor.getQueue().size());
            }
            if (type == Type.SQLITE) {
                try (Statement st = conn.createStatement()) {
                    try (ResultSet rs = st.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
                        if (rs.next()) {
                            int busy = rs.getInt(1);
                            int log = rs.getInt(2);
                            int checkpointed = rs.getInt(3);
                            if (busy != 0 || log != checkpointed) {
                                LOG.warn("UniLogin storage: WAL checkpoint incomplete (busy={}, log={}, checkpointed={})",
                                        busy, log, checkpointed);
                            } else {
                                LOG.info("UniLogin storage: WAL checkpoint complete (pages={})", checkpointed);
                            }
                        }
                    }
                } catch (SQLException e) {
                    LOG.error("UniLogin storage: WAL checkpoint failed ({})", e.getClass().getSimpleName());
                }
            } else if (type == Type.H2) {
                try (Statement st = conn.createStatement()) {
                    st.execute("SHUTDOWN");
                } catch (SQLException ignored) {
                    // connection closes anyway
                }
            }
            try {
                if (!conn.isClosed()) {
                    conn.close();
                }
            } catch (SQLException e) {
                LOG.warn("UniLogin storage: connection close failed ({})", e.getClass().getSimpleName());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOG.error("UniLogin storage: close failed ({})", e.getClass().getSimpleName());
        } finally {
            closed = true;
        }
    }

    public boolean isClosed() {
        return closed || closing;
    }

    private static void closeQuietly(Connection c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
                // ignored
            }
        }
    }
}
