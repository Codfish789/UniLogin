package io.github.codfish789.unilogin.server;

import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.util.concurrent.EventExecutor;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * P0 deadlock regression (task-130): the server thread must never wait on the Netty event
 * loop. 1.8.9 C03 movement processing holds the main-thread scheduled-task queue lock and
 * enqueues to the main thread; if the main thread synchronously waits for an event-loop task
 * (the old {@code submit(task).syncUninterruptibly()}) the two threads deadlock and the
 * 60s watchdog kills the server. {@code runOnEventLoop} must be fire-and-forget.
 */
public class ServerEventLoopNoBlockTest {

    @Test
    public void runOnEventLoopReturnsImmediatelyEvenWhenEventLoopIsBusy() throws Exception {
        EventLoopGroup group = new NioEventLoopGroup(1);
        try {
            final EventExecutor loop = group.next();
            final CountDownLatch blockerStarted = new CountDownLatch(1);
            final CountDownLatch release = new CountDownLatch(1);
            loop.execute(new Runnable() {
                @Override
                public void run() {
                    blockerStarted.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            assertTrue("event loop did not start blocker", blockerStarted.await(5, TimeUnit.SECONDS));

            final int[] ran = {0};
            long t0 = System.nanoTime();
            assertTrue(UniLoginRuntime.runOnEventLoop(loop, new Runnable() {
                @Override
                public void run() {
                    ran[0]++;
                }
            }));
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            // Old code did submit(task).syncUninterruptibly() and would block while the loop is
            // held by the blocker. New code queues and returns immediately.
            assertTrue("runOnEventLoop blocked server thread for " + elapsedMs + "ms (old deadlock bug)",
                    elapsedMs < 1000);
            assertEquals("task must not run inline off the event loop while it is busy", 0, ran[0]);

            release.countDown();
            long deadline = System.currentTimeMillis() + 5000;
            while (ran[0] == 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            assertEquals("queued event-loop task must eventually run", 1, ran[0]);
        } finally {
            group.shutdownGracefully(0, 2000, TimeUnit.MILLISECONDS).syncUninterruptibly();
        }
    }

    @Test
    public void runOnEventLoopRunsInlineWhenAlreadyOnEventLoop() throws Exception {
        EventLoopGroup group = new NioEventLoopGroup(1);
        try {
            final EventExecutor loop = group.next();
            final int[] ran = {0};
            final boolean[] result = {false};
            loop.submit(new Runnable() {
                @Override
                public void run() {
                    result[0] = UniLoginRuntime.runOnEventLoop(loop, new Runnable() {
                        @Override
                        public void run() {
                            ran[0]++;
                        }
                    });
                }
            }).get(5, TimeUnit.SECONDS);
            assertTrue(result[0]);
            assertEquals("already on event loop -> inline", 1, ran[0]);
        } finally {
            group.shutdownGracefully(0, 2000, TimeUnit.MILLISECONDS).syncUninterruptibly();
        }
    }

    @Test
    public void serverHotPathsContainNoBlockingEventLoopWaits() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get("src/main/java/io/github/codfish789/unilogin/server/UniLoginRuntime.java")),
                StandardCharsets.UTF_8);
        assertFalse("blocking syncUninterruptibly found in server runtime (task-130 deadlock)",
                src.contains(".syncUninterruptibly("));
        assertFalse("blocking .await( found in server runtime", src.contains(".await("));
        assertFalse("blocking .join( found in server runtime", src.contains(".join("));
        assertTrue("send path must use fire-and-forget loop.execute(task)",
                src.contains("loop.execute(task)"));
    }
}
