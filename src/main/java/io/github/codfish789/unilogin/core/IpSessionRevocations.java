package io.github.codfish789.unilogin.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Blocks reuse of a logged-out session while revocation is queued or storage is unavailable.
 * Only the affected account generation is blocked. A later password login issues a new epoch.
 */
public final class IpSessionRevocations {
    private static final int LIMIT = 4096;
    private final Map<Long, Entry> entries = new HashMap<>();
    private long overflowUntil;

    private static final class Entry {
        final long epoch;
        final long expiresAt;

        Entry(long epoch, long expiresAt) {
            this.epoch = epoch;
            this.expiresAt = expiresAt;
        }
    }

    public synchronized void revoke(long id, long epoch, long expiresAt, long now) {
        if (expiresAt <= now) {
            return;
        }
        Entry previous = entries.get(id);
        if (previous != null && previous.epoch > epoch) {
            return;
        }
        if (previous == null && entries.size() >= LIMIT) {
            entries.values().removeIf(entry -> entry.expiresAt <= now);
            if (entries.size() >= LIMIT) {
                // A prolonged outage must not evict a live revocation. Password login remains available.
                overflowUntil = Math.max(overflowUntil, expiresAt);
                return;
            }
        }
        entries.put(id, new Entry(epoch, expiresAt));
    }

    public synchronized boolean blocks(long id, long epoch, long now) {
        Entry entry = entries.get(id);
        if (entry != null && entry.expiresAt <= now) {
            entries.remove(id);
            entry = null;
        }
        return now < overflowUntil || (entry != null && epoch <= entry.epoch);
    }

    /** Clear only the generation for which the database write actually committed. */
    public synchronized void committed(long id, long epoch) {
        Entry entry = entries.get(id);
        if (entry != null && epoch == entry.epoch) {
            entries.remove(id);
        }
    }
}
