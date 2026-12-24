package io.github.codfish789.unilogin.core;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * In-memory pending migration table (SCHEMA.md §3.5): {@code username_lower -> {uuid, seenAt}},
 * TTL read at lookup time from configuration, bounded to 1024 entries (oldest evicted). Not persisted.
 */
public final class PendingMigrations {
    public static final class Entry {
        public final String uuid;
        public final long seenAt;

        Entry(String uuid, long seenAt) {
            this.uuid = uuid;
            this.seenAt = seenAt;
        }
    }

    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

    public synchronized void record(String usernameLower, String uuid, long now) {
        entries.remove(usernameLower);
        entries.put(usernameLower, new Entry(uuid, now));
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (entries.size() > 1024 && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    public synchronized Entry peek(String usernameLower, long now, int ttlMinutes) {
        Entry e = entries.get(usernameLower);
        if (e == null) {
            return null;
        }
        long ttlMs = Math.max(1, ttlMinutes) * 60_000L;
        if (now - e.seenAt > ttlMs) {
            entries.remove(usernameLower);
            return null;
        }
        return e;
    }

    public synchronized boolean remove(String usernameLower) {
        return entries.remove(usernameLower) != null;
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }
}
