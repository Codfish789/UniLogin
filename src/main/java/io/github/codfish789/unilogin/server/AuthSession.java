package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;

import java.security.KeyPair;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-connection authentication episode state for Minecraft 1.6.4 (no player UUID).
 *
 * <p>The map key is the normalised lower-case username. Deliberately holds NO EntityPlayer
 * reference: only name/coordinate primitives and the session's cryptographic state. On
 * disconnect or kick the session is dropped; any async result arriving later is rejected
 * by the attempt token / closed flag.</p>
 */
final class AuthSession {

    static final int MODE_UNKNOWN = 0;
    static final int MODE_GUI = 1;
    static final int MODE_CHAT = 2;

    final String name;
    final String nameLower;
    final long joinedAt;

    volatile AuthState state = AuthState.UNAUTHENTICATED;
    AuthSource authSource = AuthSource.UNKNOWN;
    volatile boolean closed;
    boolean exempt;

    /** Set when the async join precheck has produced an episode plan (main thread). */
    volatile boolean precheckDone;

    String ip = "";
    boolean ipConfirmed;

    long accountId;
    boolean accountExists;

    // challenge / nonce ledger
    byte[] nonceLedgerCurrent;
    final Map<ByteKey, NonceEntry> nonces = new LinkedHashMap<ByteKey, NonceEntry>();

    KeyPair keyPair;
    boolean keyPairPending;
    long authDeadline;
    long challengeExpiresAt;
    long graceDeadline;
    long reminderNextAt;
    /** Forced-CHAT reminder state: titleOn || (chatOn && interval > 0); legacy sessions leave false. */
    boolean reminderActive;
    /** serverAnnouncement was already delivered with the first forced-CHAT chat guide. */
    boolean chatAnnouncementSent;
    /** 1.6.4 forced-CHAT relock: attach guide/title channels after the fresh Challenge is sent. */
    boolean forcedChatReauthPending;
    boolean forcedChatReauthGuide;
    long lastAcceptedAt;
    int remainingAttempts;
    int violations;

    boolean hello;
    boolean clientCompatible;
    boolean incompatibleProtocol;
    int uiMode = MODE_UNKNOWN;
    boolean guideSent;
    int form = 1;
    /** One-time INFO log guard for denied C2S packet types (security evidence). */
    java.util.Set<String> deniedLogged;
    String clientModVersion = "";
    String locale;

    // in-flight slot (covers both protocol and chat command paths)
    boolean inFlight;
    int attemptToken;
    long pendingRequestId;
    int pendingAction;
    long pendingSince;

    // protection anchor (no EntityPlayer reference)
    boolean anchored;
    double anchorX;
    double anchorY;
    double anchorZ;
    int anchorDim;
    float anchorYaw;
    float anchorPitch;

    // pre-lock vital snapshots (prevents /logout free heal/refill)
    boolean vitalsSnapshotted;
    float snapHealth;
    int snapFoodLevel;
    float snapSaturation;
    int snapAir;
    int snapFireTicks;

    AuthSession(String name) {
        this.name = name;
        this.nameLower = name.toLowerCase(java.util.Locale.ROOT);
        this.joinedAt = System.currentTimeMillis();
    }

    boolean isLocked() {
        return !closed && !exempt && state != AuthState.AUTHENTICATED;
    }

    long remainingSeconds(long now) {
        long ms = authDeadline - now;
        if (ms <= 0) {
            return 0;
        }
        return (ms + 999L) / 1000L;
    }

    void bindAccount(long id) {
        if (id > 0) {
            this.accountId = id;
        }
    }

    static final class NonceEntry {
        final long issuedAt;
        long expiresAt;
        boolean consumed;

        NonceEntry(long issuedAt, long expiresAt) {
            this.issuedAt = issuedAt;
            this.expiresAt = expiresAt;
        }
    }

    /** Wrapper so the nonce ledger is keyed by raw 16-byte value equality (not array identity). */
    static final class ByteKey {
        final byte[] bytes;
        final int hash;

        ByteKey(byte[] bytes) {
            this.bytes = bytes.clone();
            this.hash = java.util.Arrays.hashCode(this.bytes);
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof ByteKey && java.util.Arrays.equals(bytes, ((ByteKey) o).bytes);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
