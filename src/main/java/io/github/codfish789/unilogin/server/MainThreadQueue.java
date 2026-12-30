package io.github.codfish789.unilogin.server;

import java.util.ArrayDeque;

/**
 * Bounded handoff to the server tick. Network input may be dropped under load, but must
 * never displace a completed authentication or block a Netty event loop. Only auth and
 * crypto workers wait for space in the separate completion queue.
 */
final class MainThreadQueue {
    static final int INPUT_LIMIT = 1024;
    static final int COMPLETION_LIMIT = 512;
    private final ArrayDeque<Runnable> input = new ArrayDeque<Runnable>();
    private final ArrayDeque<Runnable> completed = new ArrayDeque<Runnable>();
    private boolean preferInput;
    private boolean closed;

    synchronized boolean offerInput(Runnable task) {
        return !closed && task != null && input.size() < INPUT_LIMIT && input.offer(task);
    }

    synchronized void complete(Runnable task) {
        try {
            while (!closed && completed.size() >= COMPLETION_LIMIT) {
                wait();
            }
            if (!closed) {
                completed.add(task);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    synchronized Runnable poll() {
        if (!completed.isEmpty() && (!preferInput || input.isEmpty())) {
            preferInput = true;
            if (completed.size() == COMPLETION_LIMIT) {
                notifyAll();
            }
            return completed.poll();
        }
        preferInput = false;
        return input.poll();
    }

    synchronized void close() {
        closed = true;
        input.clear();
        completed.clear();
        notifyAll();
    }
}
