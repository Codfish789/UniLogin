package io.github.codfish789.unilogin.neoforge;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.db.Database;
import io.github.codfish789.unilogin.core.protocol.NonceLedger;
import net.minecraft.nbt.CompoundTag;

import java.security.KeyPair;
import java.util.UUID;

/** Per-connection UniLogin state. Keys are the final GameProfile UUID; no long-lived entity reference is stored. */
final class AuthSession {
    final UUID playerId;
    final String username;
    final String usernameLower;
    final String offlineUuid;
    final boolean offlineArrival;
    final UUID incomingUuid;

    AuthState state = AuthState.UNAUTHENTICATED;
    boolean closed;
    boolean hello;
    boolean clientCompatible;
    boolean graceDegraded;
    boolean incompatible;
    boolean reminderActive;
    /** persistent title reminder is currently shown to this client (cleared on auth/GUI/chat/interval0). */
    boolean titleShown;
    /** form for which the persistent title was built (1 LOGIN, 2 REGISTER; -1 = none). */
    int titleForm = -1;
    /** last displayed actionbar countdown/attempts (change -> immediate actionbar refresh). */
    int titleSeconds = -1;
    int titleAttempts = -1;

    // unauthenticated void isolation (in-memory return anchor, separate from the protection
    // anchor fields so lockdown/pending_restore anchors are never mixed up). Stale void playerdata
    // after a crash is handled at prepare time via the overworld spawn fallback.
    boolean isolationVoidActive;
    /** Hardening: reentrancy guard for restoreFromVoid (one teleport at a time). */
    boolean isolationRestoring;
    String isolationReturnDim;
    double isolationReturnX, isolationReturnY, isolationReturnZ;
    float isolationReturnYaw, isolationReturnPitch;
    net.minecraft.world.level.GameType isolationReturnGameMode;
    /** void entry failed (missing world / teleport error) -> lockdown fallback, stop pre-void filtering. */
    boolean isolationVoidFailed;
    /** kick/disconnect restore in progress -> outbound filters are off so ClearTitle/Overlay/Kick are delivered. */
    boolean isolationVoidDisconnecting;
    /** server-initiated player list resync/hide packet must bypass the self-only list filter. */
    boolean isolationListSyncBypass;
    /** true when pre-join locked session was already registered before updateEntireScoreboard. */
    boolean preJoinRegistered;

    int mode; // 0 unknown, 1 GUI, 2 CHAT
    int violations;
    int remainingAttempts;
    int currentForm = 1; // 1 LOGIN, 2 REGISTER
    int pendingAction;
    int pendingRequestIdInt;

    long authDeadline;
    long challengeIssuedAt;
    long challengeExpiresAt;
    long graceDeadline;
    long lastAcceptedAt;
    long lastGuiOpenAt;
    long nextReminderAt;
    /** LOGIN_MODE: forced-CHAT periodic chat reminder schedule (independent of the title actionbar refresh nextReminderAt). */
    long chatReminderAt = Long.MAX_VALUE;
    long lastCorrectionAt;
    long attemptToken;
    boolean inFlight;
    long pendingRequestId;
    boolean pendingFromCommand;
    boolean autoInFlight;

    KeyPair rsa;
    final NonceLedger ledger = new NonceLedger();
    byte[] currentNonce;

    String clientLocale; // from ClientHello (normalized), may be null
    String ip;
    boolean ipConfirmed;
    boolean ipSessionAllowed;
    boolean ipBanAllowed;
    boolean ipRegLimitAllowed;
    boolean strongPremium;

    boolean authSuccessFired;
    long connectedAt = System.currentTimeMillis();
    int remainingLock() {
        return remainingAttempts;
    }

    // protection anchor (in-memory)
    boolean anchored;
    String anchorDimension;
    double anchorX, anchorY, anchorZ;
    float anchorYaw, anchorPitch;
    boolean savedAllowFlying;
    boolean savedFlying;
    long savedInvulnerableTime;
    float savedHealth;
    int savedFoodLevel = -1;
    float savedSaturationLevel = -1f;
    int savedAirSupply = Integer.MIN_VALUE;
    int savedFireTicks = 0;
    boolean appliedBlindness;
    long lastGuidanceAt;

    // resolved plan for the UI form / attempt
    Database.AccountRecord account;

    // pending_restore / safeSpawn / inventoryBackup state for this episode (in-memory only; the
    // authoritative copy lives in unilogin_pending_restore until recovery succeeds and the row is
    // deleted). Never holds an entity reference.
    boolean restoreArmed;
    Database.PendingRestore restoreRow;
    CompoundTag restoreInventory;

    AuthSession(UUID playerId, String username, String offlineUuid, boolean offlineArrival) {
        this.playerId = playerId;
        this.username = username;
        this.usernameLower = username.toLowerCase(java.util.Locale.ROOT);
        this.offlineUuid = offlineUuid;
        this.offlineArrival = offlineArrival;
        this.incomingUuid = playerId;
    }

    String playerKey() {
        return playerId.toString();
    }
}
