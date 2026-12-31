package io.github.codfish789.unilogin.server;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

import static org.junit.Assert.*;

public class MainThreadQueueTest {
    private final Runnable input = new Runnable() {
        @Override public void run() {}
    };
    private final Runnable result = new Runnable() {
        @Override public void run() {}
    };

    @Test
    public void inputFloodCannotDisplaceAuthResultsOrStarveInput() {
        MainThreadQueue queue = new MainThreadQueue();
        for (int i = 0; i < MainThreadQueue.INPUT_LIMIT; i++) {
            assertTrue(queue.offerInput(input));
        }
        assertFalse(queue.offerInput(input));
        queue.complete(result);
        queue.complete(result);
        assertSame(result, queue.poll());
        assertSame(input, queue.poll());
        assertSame(result, queue.poll());
        assertTrue(queue.offerInput(input));
        assertFalse(queue.offerInput(input));
        queue.close();
        assertNull(queue.poll());
        assertFalse(queue.offerInput(input));
    }

    @Test
    public void closingAFullQueueReleasesWorkersAndDiscardsPendingTasks() throws Exception {
        final MainThreadQueue queue = new MainThreadQueue();
        for (int i = 0; i < MainThreadQueue.COMPLETION_LIMIT; i++) {
            queue.complete(result);
        }
        final CountDownLatch started = new CountDownLatch(1);
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                started.countDown();
                queue.complete(result);
            }
        });
        worker.setDaemon(true);
        worker.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(queue.offerInput(input));
        } finally {
            queue.close();
        }
        worker.join(5000);
        assertFalse(worker.isAlive());
        assertNull(queue.poll());
    }
}
