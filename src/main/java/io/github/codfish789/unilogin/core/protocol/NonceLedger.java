package io.github.codfish789.unilogin.core.protocol;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-episode nonce ledger implementing PROTOCOL.md section 5.7: issued nonces are tracked with
 * {@code consumed}/{@code expiresAt}; replay of a consumed nonce is reported as REPLAYED without
 * rotating; expired nonces are reported as EXPIRED; unknown nonces as INVALID. Consumption is
 * atomic (the ledger is synchronized) and happens before any slow hash/database work.
 */
public final class NonceLedger {
    /** Outcome of a nonce check-and-consume. */
    public enum State {
        OK, INVALID, REPLAYED, EXPIRED
    }

    private static final int MAX_ENTRIES = 64;

    private static final class Entry {
        final long issuedAt;
        long expiresAt;
        boolean consumed;

        Entry(long issuedAt, long expiresAt) {
            this.issuedAt = issuedAt;
            this.expiresAt = expiresAt;
        }
    }

    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private String currentKey;

    private static String key(byte[] nonce) {
        StringBuilder sb = new StringBuilder(nonce.length * 2);
        for (byte b : nonce) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /** Registers a newly issued Challenge nonce and makes it the current one; older current entries expire immediately. */
    public synchronized void register(byte[] nonce, long now, long expiresAt) {
        if (currentKey != null) {
            Entry previous = entries.get(currentKey);
            if (previous != null && !previous.consumed && previous.expiresAt > now) {
                previous.expiresAt = now;
            }
        }
        String k = key(nonce);
        entries.put(k, new Entry(now, expiresAt));
        currentKey = k;
        prune();
    }

    /**
     * Checks the nonce and atomically consumes it when valid.
     *
     * @param nonce        nonce from the decrypted plaintext
     * @param now          current server time (ms)
     * @param authDeadline episode authentication deadline (ms); reaching it expires every nonce
     * @return classification; only {@link State#OK} consumes the nonce
     */
    public synchronized State checkAndConsume(byte[] nonce, long now, long authDeadline) {
        if (nonce == null || nonce.length != ProtocolConstants.NONCE_LEN) {
            return State.INVALID;
        }
        Entry entry = entries.get(key(nonce));
        if (entry == null) {
            return State.INVALID;
        }
        if (entry.consumed) {
            return State.REPLAYED;
        }
        if (now >= entry.expiresAt || now >= authDeadline) {
            return State.EXPIRED;
        }
        entry.consumed = true;
        return State.OK;
    }

    /** True when the given nonce is the current active (unconsumed, unexpired) challenge nonce. */
    public synchronized boolean isCurrent(byte[] nonce, long now) {
        if (currentKey == null || nonce == null) {
            return false;
        }
        Entry entry = entries.get(currentKey);
        return entry != null && !entry.consumed && now < entry.expiresAt && currentKey.equals(key(nonce));
    }

    /** Marks the current nonce as expired/replaced without consuming it (used on rotation and teardown). */
    public synchronized void invalidateCurrent(long now) {
        if (currentKey != null) {
            Entry e = entries.get(currentKey);
            if (e != null && !e.consumed && e.expiresAt > now) {
                e.expiresAt = now;
            }
        }
        currentKey = null;
    }

    /** Clears all state (episode teardown). */
    public synchronized void clear() {
        entries.clear();
        currentKey = null;
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized boolean hasCurrent() {
        return currentKey != null;
    }

    private void prune() {
        if (entries.size() <= MAX_ENTRIES) {
            return;
        }
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (entries.size() > MAX_ENTRIES && it.hasNext()) {
            Map.Entry<String, Entry> e = it.next();
            if (!e.getKey().equals(currentKey) && (e.getValue().consumed || e.getValue().expiresAt > 0)) {
                it.remove();
            }
        }
    }

    static byte[] copyNonce(byte[] nonce) {
        return Arrays.copyOf(nonce, nonce.length);
    }
}
