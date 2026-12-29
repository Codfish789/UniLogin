package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.db.Records;

import java.security.KeyPair;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Per-connection authentication episode state. Deliberately holds NO EntityPlayer
 * reference: only the final GameProfile UUID/name and plain coordinates, so nothing
 * leaks after disconnect.
 */
final class AuthSession {

    static final int MODE_UNKNOWN = 0;
    static final int MODE_GUI = 1;
    static final int MODE_CHAT = 2;

    final UUID uuid;
    final String name;
    final String nameLower;
    final long joinedAt;

    volatile AuthState state = AuthState.UNAUTHENTICATED;
    AuthSource authSource = AuthSource.UNKNOWN;
    volatile boolean exempt;
    volatile boolean closed;

    /** Set only when the async join precheck has produced an episode plan (main thread). */
    volatile boolean precheckDone;

    // effective-IP information
    String ip = "";
    boolean ipConfirmed;
    boolean ipProxied;

    // account snapshot / identity plan
    long accountId;
    boolean accountExists;
    boolean strongPremium;
    boolean offlineArrival;
    boolean migrationRequired;
    boolean renameToNewName;
    String newCanonicalName;
    String newLowerName;
    String newOfflineUuid;

    // challenge / episode
    byte[] nonceLedgerCurrent; // current active nonce (null if none)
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
    /** UX standard task-40: persistent chat-mode title reminder state (per player). */
    boolean titleShown;
    int titleForm = -1;
    /** Locale the persistent title/subtitle/actionbar were last started with (late ClientSettings refresh). */
    String titleLocale;
    /** Attempts value shown in the last actionbar (immediate refresh on wrong-password changes). */
    int titleAttempts = -1;
    long titleNextAt;
    /**
     * Deliberate outbound packets (UniLogin chat/title clear/meta resync while locked) that must
     * pass the locked-info outbound filter exactly once. Keyed by packet identity; removed by
     * the outbound handler on the Netty thread (hence concurrent).
     */
    final java.util.concurrent.ConcurrentHashMap<Object, Boolean> outboundBypass =
            new java.util.concurrent.ConcurrentHashMap<Object, Boolean>();
    long lastAcceptedAt;
    long lastGuiOpenAt;
    long lastGuiModeAt;
    int remainingAttempts;
    int violations;
    volatile boolean hello;
    boolean clientCompatible;
    boolean incompatibleProtocol;
    int uiMode = MODE_UNKNOWN;
    boolean guiOpen;
    int form = 1;
    String clientModVersion = "";
    volatile String locale = null;

    // in-flight slot
    boolean inFlight;
    int attemptToken;
    long pendingRequestId;
    int pendingAction;
    long lastSubmittedAt;

    // protection anchor (no EntityPlayer reference)
    boolean anchored;
    double anchorX, anchorY, anchorZ;
    int anchorDim;
    float anchorYaw, anchorPitch;

    // pre-lock vitals snapshot (M-01: never heal/refill above entry snapshot on /logout)
    boolean vitalsSnapshotted;
    float snapHealth;
    int snapFoodLevel;
    float snapSaturation;
    int snapAir;
    int snapFireTicks;

    // active Netty channel owning this session's inbound guard (H-12)
    volatile io.netty.channel.Channel guardChannel;

    // command path single-submission lock shares the same inFlight slot

    AuthSession(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
        this.nameLower = name.toLowerCase(java.util.Locale.ROOT);
        this.joinedAt = System.currentTimeMillis();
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

    /** Wrapper so the nonce ledger can be keyed by raw 16-byte equality (no array identity). */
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

    long remainingSeconds(long now) {
        long ms = authDeadline - now;
        if (ms <= 0) {
            return 1;
        }
        return Math.min(3600, (ms + 999) / 1000);
    }

    /** Locked-state tick may run only after precheck finished (authDeadline is initialised). */
    boolean lockedTickEligible() {
        return precheckDone;
    }

    /** Precheck is still pending and the auth window measured from entering Play has elapsed. */
    boolean precheckTimedOut(long now) {
        return !precheckDone && authDeadline > 0L && now >= authDeadline;
    }

    boolean isUsable() {
        return state == AuthState.AUTHENTICATED || state == AuthState.EXEMPT;
    }

    boolean isLocked() {
        return !exempt && state != AuthState.AUTHENTICATED && state != AuthState.EXEMPT;
    }

    /**
     * Remember the database row id of the authenticated/registered account for this
     * connection episode. Without this, a fresh registration left accountId=0 for the rest
     * of the session, so self-service /changepassword /unregister and /logout DB updates
     * looked up id 0 and failed with ERR_NOT_REGISTERED (E2E defect E).
     */
    void bindAccount(long id) {
        if (id > 0L) {
            accountId = id;
            accountExists = true;
        }
    }

    void record(Records.Account a) {        if (a == null) {
            accountExists = false;
            accountId = 0;
            authSource = AuthSource.UNKNOWN;
            return;
        }
        accountExists = true;
        accountId = a.id;
        authSource = toSource(a.authSource);
    }

    static AuthSource toSource(String s) {
        if ("OFFLINE".equals(s)) {
            return AuthSource.OFFLINE;
        }
        if ("PREMIUM_VERIFIED".equals(s)) {
            return AuthSource.PREMIUM_VERIFIED;
        }
        return AuthSource.UNKNOWN;
    }

    /** Invalidate any in-flight verification/pending request after an admin binding change. */
    void sessionInvalidated() {
        attemptToken++;
        inFlight = false;
        pendingRequestId = 0;
        keyPair = null;
        nonces.clear();
        nonceLedgerCurrent = null;
    }
}
