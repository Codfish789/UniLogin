package io.github.codfish789.unilogin.neoforge;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Serializes the two NeoForge filter updates during the transition to play for vanilla peers.
 * Only local channel work is awaited. A closing or stalled channel must not hold up the server.
 */
public final class ConfigurationTransition {
    private ConfigurationTransition() {}

    public static boolean awaitOutboundSetup(Executor eventLoop) {
        CountDownLatch completed = new CountDownLatch(1);
        try {
            eventLoop.execute(completed::countDown);
            return completed.await(100, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException closed) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
