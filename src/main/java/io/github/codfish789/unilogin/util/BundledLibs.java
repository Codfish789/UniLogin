package io.github.codfish789.unilogin.util;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;

/**
 * Isolated loader for UniLogin's bundled third-party libraries ({@code unilogin-libs.jar}).
 *
 * <p>Third-party libraries (jBCrypt and JDBC drivers) are packaged strictly inside the nested
 * {@code unilogin-libs.jar} resource inside the Universal Jar and are NEVER added to FML's
 * {@code ModClassLoader} or {@code LaunchClassLoader}. This avoids ASM 4.1 major-52 scan
 * errors on 1.6.4 and prevents any driver or transitive library from colliding with other
 * mods on the root classpath.</p>
 *
 * <p>At runtime (packaged jar), the nested archive is extracted once to a content-addressed
 * file under {@code <gameDir>/config/unilogin/lib/} (fallback: system temp dir) and loaded
 * through a single isolated {@link URLClassLoader} whose parent is the JVM platform/extension
 * classloader. In dev/test runs where {@code unilogin-libs.jar} is absent,
 * {@link #isolatedClassLoader()} returns {@code null} and callers use the normal classpath.</p>
 */
public final class BundledLibs {

    public static final String RESOURCE = "unilogin-libs.jar";
    private static final Log LOG = Log.getLogger("UniLogin");

    private static volatile File cacheBaseDir;
    private static volatile File depsJar;
    private static volatile URLClassLoader isolatedLoader;
    private static volatile boolean probeCompleted;

    private BundledLibs() {
    }

    /** Record the game/server root directory used to store the extracted library cache. */
    public static void setCacheBaseDir(File gameDir) {
        if (gameDir != null) {
            cacheBaseDir = gameDir;
        }
    }

    /** The extracted dependency archive, or null when running unpacked (dev/test). */
    public static File depsJarFile() {
        ensureExtracted();
        return depsJar;
    }

    /**
     * Prepare the extracted dependency archive and isolated classloader (does NOT pollute
     * {@code ModClassLoader} / {@code LaunchClassLoader}).
     */
    public static boolean install(File gameDir) {
        setCacheBaseDir(gameDir);
        return isolatedClassLoader() != null;
    }

    /**
     * Returns the isolated {@link URLClassLoader} backed by {@code unilogin-libs.jar}, or
     * {@code null} when running unpacked (e.g. unit tests / dev classpath).
     */
    public static ClassLoader isolatedClassLoader() {
        URLClassLoader existing = isolatedLoader;
        if (existing != null) {
            return existing;
        }
        if (probeCompleted) {
            return null;
        }
        return ensureExtracted();
    }

    private static synchronized URLClassLoader ensureExtracted() {
        if (isolatedLoader != null) {
            return isolatedLoader;
        }
        if (probeCompleted) {
            return null;
        }
        InputStream in = null;
        try {
            ClassLoader cl = BundledLibs.class.getClassLoader();
            in = cl == null ? null : cl.getResourceAsStream(RESOURCE);
            if (in == null) {
                probeCompleted = true;
                return null;
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream(65536);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            byte[] raw = bos.toByteArray();
            if (raw.length == 0) {
                probeCompleted = true;
                return null;
            }
            String tag = sha256Prefix12(raw);
            File dir = resolveCacheDir();
            if (dir == null) {
                LOG.error("UniLogin: cannot create a directory for bundled libraries");
                return null;
            }
            File out = new File(dir, "unilogin-deps-" + tag + ".jar");
            if (!matchesBundle(out, raw)) {
                File tmp = Files.createTempFile(dir.toPath(), "unilogin-deps-", ".jar").toFile();
                try {
                    Files.write(tmp.toPath(), raw);
                    try {
                        Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException busy) {
                        // Windows can lock the cached jar while another game instance is running.
                        if (!matchesBundle(out, raw)) {
                            out = tmp;
                            out.deleteOnExit();
                        }
                    }
                } finally {
                    if (out != tmp) {
                        Files.deleteIfExists(tmp.toPath());
                    }
                }
            }
            ClassLoader parent = ClassLoader.getSystemClassLoader().getParent();
            URLClassLoader loader = new URLClassLoader(new URL[]{out.toURI().toURL()}, parent);
            depsJar = out;
            isolatedLoader = loader;
            probeCompleted = true;
            LOG.info("UniLogin isolated libraries ready: {} ({} bytes)", out.getAbsolutePath(), out.length());
            return loader;
        } catch (Throwable t) {
            LOG.error("UniLogin: failed to prepare isolated bundled libraries ({})", t.toString());
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                    // ignored
                }
            }
        }
    }

    /** The filename and length are cache hints. Only load the bytes shipped with this mod. */
    static boolean matchesBundle(File file, byte[] bundled) {
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() != bundled.length) {
            return false;
        }
        try (InputStream in = Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[65536];
            int offset = 0;
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (count > bundled.length - offset) {
                    return false;
                }
                for (int i = 0; i < count; i++) {
                    if (buffer[i] != bundled[offset++]) {
                        return false;
                    }
                }
            }
            return offset == bundled.length;
        } catch (IOException unreadable) {
            return false;
        }
    }

    private static File resolveCacheDir() {
        File base = cacheBaseDir;
        if (base != null) {
            File dir = new File(base, "config/unilogin/lib");
            if (dir.isDirectory() || dir.mkdirs()) {
                return dir;
            }
        }
        File tmp = new File(System.getProperty("java.io.tmpdir", "."), "unilogin-lib");
        if (tmp.isDirectory() || tmp.mkdirs()) {
            return tmp;
        }
        return null;
    }

    private static String sha256Prefix12(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            char[] hex = "0123456789abcdef".toCharArray();
            char[] out = new char[12];
            for (int i = 0; i < 6; i++) {
                int v = d[i] & 0xFF;
                out[i * 2] = hex[v >>> 4];
                out[i * 2 + 1] = hex[v & 0x0F];
            }
            return new String(out);
        } catch (Exception e) {
            return Integer.toHexString(data.length);
        }
    }
}
