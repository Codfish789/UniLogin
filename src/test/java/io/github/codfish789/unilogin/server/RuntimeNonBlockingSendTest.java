package io.github.codfish789.unilogin.server;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;

import org.junit.Test;

/**
 * P0 deadlock regression guard (found by a real 1.8.9 client, same pattern in 1.9.4):
 *
 * <p>An earlier {@code runSendOnEventLoop} used
 * {@code ch.eventLoop().submit(task).syncUninterruptibly()} when called from the server
 * thread (metadata hide/restore, own chat). With concurrent C03 movement, the server thread
 * waited on the Netty event loop while the event loop handled an inbound movement packet that
 * schedules a task onto the main thread's WorldServer queue (monitor wait) — a classic
 * deadlock. Auth followed by {@code /logout} froze the server until the watchdog killed it.</p>
 *
 * <p>The fix dispatches the bypass-wrapped task with {@code eventLoop().execute(task)}
 * (fire-and-forget; the ThreadLocal bypass marker is installed inside the event-loop task by
 * the runMetaBypassOnEventLoop/runOwnChatOnEventLoop wrappers). This test pins the structural
 * invariant on the compiled production class: no Netty blocking wait remains.</p>
 */
public class RuntimeNonBlockingSendTest {

    private static byte[] classBytes(Class<?> type) throws Exception {
        String path = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(path)) {
            assertNotNull("missing class bytes " + path, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    @Test
    public void runtimeSendsNeverBlockTheServerThreadOnTheNettyEventLoop() throws Exception {
        String pool = new String(classBytes(UniLoginRuntime.class), StandardCharsets.ISO_8859_1);
        for (String forbidden : new String[]{"syncUninterruptibly", "awaitTerminationUninterruptibly",
                "Future.get", "CountDownLatch"}) {
            assertFalse("server-thread send path must not contain blocking wait '" + forbidden + "'",
                    pool.contains(forbidden));
        }
        // The event-loop dispatch helper and both bypass wrappers must still exist (not deleted
        // to satisfy the check above) and remain private static implementation details.
        Method dispatch = UniLoginRuntime.class.getDeclaredMethod("runSendOnEventLoop",
                net.minecraft.entity.player.EntityPlayerMP.class, Runnable.class);
        assertTrue(Modifier.isStatic(dispatch.getModifiers()));
        assertTrue(Modifier.isPrivate(dispatch.getModifiers()));
        for (String wrapper : new String[]{"runMetaBypassOnEventLoop", "runOwnChatOnEventLoop"}) {
            Method m = UniLoginRuntime.class.getDeclaredMethod(wrapper,
                    net.minecraft.entity.player.EntityPlayerMP.class, Runnable.class);
            assertTrue(wrapper + " must stay static/private", Modifier.isStatic(m.getModifiers())
                    && Modifier.isPrivate(m.getModifiers()));
        }
    }
}
