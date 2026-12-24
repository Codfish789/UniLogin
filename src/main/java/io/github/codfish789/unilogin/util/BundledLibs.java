package io.github.codfish789.unilogin.util;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModClassLoader;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Bootstrap for UniLogin's bundled third-party libraries on Minecraft 1.6.4.
 *
 * <p>FML 6.4's mod-jar scanner ({@code JarDiscoverer}/{@code ASMModParser}) uses ASM 4.1,
 * which rejects class-file major 52. The bundled JDBC drivers and H2 are modern Java 8
 * libraries (major 52, with default interface methods) and cannot be downgraded to major
 * 51, nor unzipped into the top-level mod jar without the scanner logging SEVERE errors and
 * aborting its scan. They are therefore stored as a nested archive {@code unilogin-libs.jar}
 * inside the single Universal Jar (no {@code .class} entries at the top level besides our
 * major-51 classes).</p>
 *
 * <p>At mod pre-initialisation this class extracts the nested archive to
 * {@code <gameDir>/config/unilogin/lib/unilogin-deps-<version>.jar} and registers it with
 * FML's {@code ModClassLoader} (which forwards to the LaunchClassLoader), so ordinary
 * dependencies such as jBCrypt load through the normal mod classloader. {@link
 * #depsJarFile()} is also used by {@code Storage} to construct the isolated driver
 * {@code URLClassLoader} (the same pattern as the 1.7.10 branch).</p>
 */
public final class BundledLibs {

    public static final String RESOURCE = "unilogin-libs.jar";
    private static final String FILE_NAME = "unilogin-deps-1.0.0.jar";
    private static final Log LOG = Log.getLogger("UniLogin");

    private static volatile File depsJar;
    private static volatile boolean installed;

    private BundledLibs() {
    }

    /** The extracted dependency archive, or null before {@link #install(File)} succeeds. */
    public static File depsJarFile() {
        return depsJar;
    }

    public static synchronized boolean install(File gameDir) {
        if (installed && depsJar != null && depsJar.isFile()) {
            return true;
        }
        InputStream in = null;
        try {
            ClassLoader cl = BundledLibs.class.getClassLoader();
            in = cl.getResourceAsStream(RESOURCE);
            if (in == null) {
                LOG.error("UniLogin: bundled library archive '{}' is missing from the jar; "
                        + "SQLite/BCrypt drivers will not be available", RESOURCE);
                return false;
            }
            File dir = new File(gameDir, "config/unilogin/lib");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                dir = new File(System.getProperty("java.io.tmpdir", "."), "unilogin-lib");
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    LOG.error("UniLogin: cannot create a directory for bundled libraries");
                    return false;
                }
            }
            File out = new File(dir, FILE_NAME);
            File tmp = new File(dir, FILE_NAME + ".tmp");
            OutputStream os = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                }
                os.flush();
            } finally {
                try {
                    os.close();
                } catch (Exception ignored) {
                    // ignored
                }
            }
            if (out.exists() && !out.delete()) {
                // another process may hold it; fall back to a unique name
                out = new File(dir, "unilogin-deps-1.0.0-" + System.nanoTime() + ".jar");
            }
            if (!tmp.renameTo(out)) {
                // Windows: destination vanished but rename may still fail across volumes
                java.nio.file.Files.move(tmp.toPath(), out.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            depsJar = out;
            try {
                ModClassLoader mcl = (ModClassLoader) Loader.instance().getModClassLoader();
                mcl.addFile(out);
            } catch (Throwable t) {
                LOG.error("UniLogin: could not add bundled libraries to the mod classloader ({})", t.toString());
                return false;
            }
            installed = true;
            LOG.info("UniLogin bundled libraries ready: {} ({} bytes)", out.getAbsolutePath(), out.length());
            return true;
        } catch (Throwable t) {
            LOG.error("UniLogin: failed to prepare bundled libraries ({})", t.toString());
            return false;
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
}
