package io.github.codfish789.unilogin.util;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;

/**
 * Isolated loader for UniLogin's bundled third-party libraries ({@code unilogin-libs.jar}).
 *
 * <p>Third-party libraries (jBCrypt and JDBC drivers) are packaged strictly inside the nested
 * {@code unilogin-libs.jar} resource inside the Universal Jar and are NEVER placed on FML's
 * {@code LaunchClassLoader}. At runtime they are extracted once to a content-addressed file
 * under {@code <gameDir>/config/unilogin/lib/} and loaded through a single isolated
 * {@link URLClassLoader} whose parent is the JVM platform/extension classloader (pure Java 8+,
 * compatible with Java 8 through Java 25 / GTNH lwjgl3ify, no {@code sun.*}/{@code Unsafe}).</p>
 */
public final class BundledLibs {

    public static final String RESOURCE = "unilogin-libs.jar";
    private static final Logger LOG = LogManager.getLogger("UniLogin");

    private static volatile File cacheBaseDir;
    private static volatile File depsJar;
    private static volatile URLClassLoader isolatedLoader;
    private static volatile boolean probeCompleted;

    private BundledLibs() {
    }

    public static void setCacheBaseDir(File gameDir) {
        if (gameDir != null) {
            cacheBaseDir = gameDir;
        }
    }

    public static File depsJarFile() {
        ensureExtracted();
        return depsJar;
    }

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
                LOG.error("UniLogin: cannot create directory for isolated bundled libraries");
                return null;
            }
            File out = new File(dir, "unilogin-deps-" + tag + ".jar");
            if (!out.isFile() || out.length() != raw.length) {
                File tmp = new File(dir, "unilogin-deps-" + tag + "-" + System.nanoTime() + ".tmp");
                OutputStream os = new FileOutputStream(tmp);
                try {
                    os.write(raw);
                    os.flush();
                } finally {
                    try {
                        os.close();
                    } catch (Exception ignored) {
                        // ignored
                    }
                }
                if (!tmp.renameTo(out)) {
                    try {
                        Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    } catch (Exception moveEx) {
                        if (out.isFile() && out.length() == raw.length) {
                            try {
                                tmp.delete();
                            } catch (Exception ignored) {
                                // ignored
                            }
                        } else {
                            out = tmp;
                            out.deleteOnExit();
                        }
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
