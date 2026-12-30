package io.github.codfish789.unilogin.forge;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.UniLoginApiException;
import io.github.codfish789.unilogin.api.event.UniLoginAuthFailureEvent;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.LogoutReason;
import io.github.codfish789.unilogin.api.RegistrationTrigger;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.api.ApiRuntime;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.client.ClientViewPolicy;
import io.github.codfish789.unilogin.core.client.LoginModePolicy;
import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.isolation.MoveGuardPolicy;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.db.Database;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.NonceLedger;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import io.github.codfish789.unilogin.core.protocol.ProtocolCrypto;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.protocol.WireCodec;
import io.github.codfish789.unilogin.core.restore.RestoreCodec;
import io.github.codfish789.unilogin.core.security.LoginExemptionPolicy;
import io.github.codfish789.unilogin.core.security.PasswordHasher;
import io.github.codfish789.unilogin.core.security.PasswordPolicy;
import io.github.codfish789.unilogin.core.util.IpUtil;
import io.github.codfish789.unilogin.core.util.Log4jCommandFilter;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundResetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.bossevents.CustomBossEvent;
import net.minecraft.server.bossevents.CustomBossEvents;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Server runtime for the Fabric 26.4.1 branch: config/i18n/storage/audit lifecycle, per-connection
 * protocol state machine (PROTOCOL v1), chat command authentication, admin operations and API
 * backend. All mutable session state is touched on the server main thread; crypto/BCrypt/JDBC work
 * runs on bounded pools and results are posted back with {@code server.execute}.
 */
public final class UniLoginServer {
    public static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("unilogin", "auth");
    private static volatile UniLoginServer INSTANCE;

    public static UniLoginServer get() {
        return INSTANCE;
    }

    public static UniLoginServer peek() {
        return INSTANCE;
    }

    static final Logger LOG = UniLoginForge.LOGGER;

    MinecraftServer server;
    Path gameDir;
    volatile UniLoginConfig config = UniLoginConfig.defaults();
    I18n i18n;
    Database db;
    AuditLog audit;
    ThreadPoolExecutor authPool;
    ThreadPoolExecutor cryptoPool;
    final Map<UUID, AuthSession> sessions = new ConcurrentHashMap<>();
    private final io.github.codfish789.unilogin.core.IpSessionRevocations ipRevocations =
            new io.github.codfish789.unilogin.core.IpSessionRevocations();
    final Map<String, PendingMigration> pendingMigrations = new ConcurrentHashMap<>();
    final Map<String, PurgePending> pendingPurges = new ConcurrentHashMap<>();
    final SecureRandom random = new SecureRandom();
    final Set<String> warnedOnce = ConcurrentHashMap.newKeySet();
    volatile boolean stopping;
    volatile boolean storageOk;
    volatile boolean initialized;
    long lastMaintenanceAt;

    // ------------------------------------------------------------------ small data types

    static final class PendingMigration {
        final String uuid;
        final long seenAt;

        PendingMigration(String uuid, long seenAt) {
            this.uuid = uuid;
            this.seenAt = seenAt;
        }
    }

    static final class PurgePending {
        final int days;
        final long expireAt;

        PurgePending(int days, long expireAt) {
            this.days = days;
            this.expireAt = expireAt;
        }
    }

    static final class Resolution {
        int kind;
        Database.AccountRecord account;
        ResultCode kickCode;
        String kickKey;
        String conflictAction;
        boolean rename;
        String renameLower;
        String renameCanonical;
        String renameOffline;
        boolean upgradePremium;
        String bindUuid;
        boolean ipSessionRenew;
        boolean strong;
    }

    static final int R_OFFLINE_LOGIN = 1;
    static final int R_OFFLINE_NEW = 2;
    static final int R_PASSWORD = 3;
    static final int R_AUTO = 4;
    static final int R_FIRST_PASSWORD = 5;
    static final int R_MIGRATE = 6;
    static final int R_UNKNOWN_NEW = 7;
    static final int R_AUTO_PROVISION = 8;
    static final int R_KICK = 9;

    /** Main-thread check shared by login and the asynchronous pending-restore completion. */
    static final class AuthAttempt {
        private AuthAttempt() {}

        static boolean isPending(AuthSession current, AuthSession expected, long token) {
            return current == expected && expected != null && !expected.closed && expected.attemptToken == token
                    && expected.inFlight && expected.state == AuthState.AUTHENTICATING;
        }
    }

    static final class Outcome {
        int action;
        long requestId;
        int code;
        int authMethod;
        int remainingAttempts = 0xFF;
        int retryAfterMs;
        long banRemainingMs;
        boolean authenticated;
        boolean terminal;
        int kickReason;
        String kickKey;
        String failureKey;
        boolean rotate;
        boolean registerEvent;
        RegistrationTrigger trigger;
        boolean successEvent;
        AuthSource authSource;
        AuthMethod apiMethod;
        boolean failureEvent;
        AuthMethod failMethod;
        int failedAttemptsForEvent;
        boolean fromCommand;
        String commandMessageKey;
        int nextForm;
        int newRemainingAttempts; // used on password failure
        boolean hasNewRemaining;
        Database.AccountRecord account;
        Runnable onSuccessCallback;
        Runnable onRestoreFailCallback;
    }

    // ------------------------------------------------------------------ text / i18n helpers

    /** task-81 26.4.1: running server reference for pre-accept duplicate-login checks. */
    public MinecraftServer getServer() {
        return server;
    }

    /**
     * task-81 26.4.1: localized duplicate-login disconnect text for the rejected NEW connection
     * (the existing session is kept untouched). Sent via {@code ServerCommonPacketListenerImpl.disconnect(Component)}
     * from the login-hello and configuration-finished guards.
     */
    public Component duplicateLoginMessage() {
        try {
            if (i18n != null) {
                String loc = i18n.defaultLocale();
                String msg = i18n.format(loc, "unilogin.kick.alreadyOnline", Map.of());
                if (msg != null && !msg.isEmpty()) {
                    return ChatFx.plain(msg);
                }
            }
        } catch (Throwable ignored) {
            // fall through to the English fallback
        }
        return ChatFx.plain("You are already online.");
    }

    String localeFor(ServerPlayer player) {
        AuthSession s = player == null ? null : sessions.get(player.getUUID());
        if (s != null && s.clientLocale != null) {
            String n = I18n.normalizeLocale(s.clientLocale);
            if (!n.isEmpty() && i18n.hasLocale(n)) {
                return n;
            }
        }
        return i18n.defaultLocale();
    }

    static String errorKeyFor(int code) {
        switch (code) {
            case 0: return "unilogin.error.generic";
            case 1: return "unilogin.error.invalid_password";
            case 2: return "unilogin.error.not_registered";
            case 3: return "unilogin.error.already_registered";
            case 4: return "unilogin.error.password_too_short";
            case 5: return "unilogin.error.password_too_long";
            case 6: return "unilogin.error.password_charset";
            case 7: return "unilogin.error.password_equals_username";
            case 8: return "unilogin.error.password_weak";
            case 9: return "unilogin.error.confirm_mismatch";
            case 10: return "unilogin.error.username_mismatch";
            case 11: return "unilogin.error.rate_limited";
            case 12: return "unilogin.error.in_flight";
            case 13: return "unilogin.error.server_busy";
            case 14: return "unilogin.error.nonce_invalid";
            case 15: return "unilogin.error.nonce_expired";
            case 16: return "unilogin.error.nonce_replayed";
            case 17: return "unilogin.error.decrypt_failed";
            case 18: return "unilogin.error.bad_request";
            case 19: return "unilogin.error.unsupported_action";
            case 20: return "unilogin.error.already_authenticated";
            case 21: return "unilogin.error.register_disabled";
            case 22: return "unilogin.error.register_ip_limit";
            case 23: return "unilogin.error.account_temp_banned";
            case 24: return "unilogin.error.ip_temp_banned";
            case 25: return "unilogin.error.too_many_attempts";
            case 26: return "unilogin.error.idle_timeout";
            case 27: return "unilogin.error.identity_conflict";
            case 28: return "unilogin.error.storage_unavailable";
            case 29: return "unilogin.error.shutting_down";
            case 30: return "unilogin.error.protocol_version";
            case 31: return "unilogin.error.protocol_violation";
            case 32: return "unilogin.error.admin_disconnect";
            case 33: return "unilogin.error.internal_error";
            case 34: return "unilogin.error.unsupported_message";
            case 35: return "unilogin.error.invalid_state";
            case 36: return "unilogin.error.preauth_denied";
            case 37: return "unilogin.error.restore_failed";
            default: return "unilogin.error.generic";
        }
    }

    static String kickKeyFor(int code) {
        switch (code) {
            case 23: return "unilogin.kick.accountTempBanned";
            case 24: return "unilogin.kick.ipTempBanned";
            case 25: return "unilogin.kick.tooManyAttempts";
            case 26: return "unilogin.kick.timeout";
            case 27: return "unilogin.kick.identityConflict";
            case 28: return "unilogin.kick.storageUnavailable";
            case 29: return "unilogin.kick.shuttingDown";
            case 31: return "unilogin.error.protocol_violation";
            case 32: return "unilogin.kick.adminDisconnect";
            case 33: return "unilogin.kick.internalError";
            case 36: return "unilogin.kick.preauthDenied";
            case 37: return "unilogin.kick.restoreFailed";
            default: return "unilogin.kick.generic";
        }
    }

    private Map<String, Object> minutesArgs(long ms) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("minutes", Math.max(1, (ms + 59_999L) / 60_000L));
        return a;
    }

    Component text(ServerPlayer player, String key, Map<String, ?> args) {
        String loc = localeFor(player);
        String raw = i18n.format(loc, key, args);
        return ChatFx.render(raw, i18n, loc);
    }

    /**
     * Vanilla UI style v2: every in-game chat/system feedback line starts with the legacy
     * {@code &8[&bUniLogin&8]&r } prefix. Messages whose template lacks {@code {prefix}} (e.g.
     * invalid_password, confirm_mismatch) get it here; already-prefixed lines are not duplicated.
     * Console/log paths are unaffected.
     */
    static String withChatPrefix(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (I18n.stripColors(text).startsWith("[UniLogin]")) {
            return text;
        }
        return "&8[&bUniLogin&8]&r " + text;
    }

    void chat(ServerPlayer player, String key, Map<String, ?> args) {
        if (player == null) {
            return;
        }
        try {
            String loc = localeFor(player);
            Map<String, Object> all = new LinkedHashMap<>();
            if (args != null) {
                all.putAll(args);
            }
            // Vanilla v2: invalid_password now includes "{attempts} attempts left"; callers that
            // do not pass the arg (command/changepassword/bind/unregister paths) get the real
            // session count filled here so a literal placeholder never leaks.
            String tmpl = i18n.raw(loc, key);
            if (tmpl != null && tmpl.contains("{attempts}") && !all.containsKey("attempts")) {
                AuthSession s = sessions.get(player.getUUID());
                all.put("attempts", s == null ? 0 : ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts));
            }
            String raw = i18n.format(loc, key, all);
            player.sendSystemMessage(ChatFx.render(withChatPrefix(raw), i18n, loc), false);
        } catch (Throwable t) {
            LOG.debug("[UniLogin] chat send failed: {}", t.getClass().getSimpleName());
        }
    }

    void disconnect(ServerPlayer player, String key, Map<String, ?> args) {
        if (player == null) {
            return;
        }
        // task-43: restore gamemode + overworld/return position before any kick/timeout/shutdown
        // disconnect so playerdata is never saved while the player is in the void dimension.
        AuthSession s = null;
        try {
            s = sessions.get(player.getUUID());
            if (s != null) {
                // task-76/82: clear title/actionbar while still in the void (filters still see void
                // active), then disable all outbound filters for the drain/restore so ClearTitle,
                // actionbar, Respawn/position and the Kick packet are delivered exactly as before.
                s.isolationVoidDisconnecting = true;
                clearTitle(s, player);
            }
        } catch (Throwable ignored) {
            // best-effort; onPreDisconnectRestore/reconnect rescue provide further fallbacks
        }
        try {
            String loc = localeFor(player);
            String raw = i18n.format(loc, key, args);
            player.connection.disconnect(ChatFx.plain(raw));
        } catch (Throwable t) {
            LOG.debug("[UniLogin] disconnect failed: {}", t.getClass().getSimpleName());
        }
        // 26.4.1: send the Disconnect packet FIRST, then restore the player's world/gamemode.
        // Restoring before the disconnect makes vanilla start streaming overworld chunk batches;
        // closing immediately after that resets the socket (observed on raw/no-mod clients:
        // ECONNRESET with no kick_disconnect packet). After the disconnect is queued the pending
        // close keeps chunk sends off the wire, while this same-tick restore still updates the
        // player state before vanilla saves/removes the player (playerdata lands in the
        // overworld). onPreDisconnectRestore remains the fallback for abrupt client disconnects.
        if (s != null) {
            try {
                ProtectionManager.restoreFromVoid(s, player);
            } catch (Throwable ignored) {
                // reconnect rescue will move a stale void playerdata back to the overworld
            }
        }
    }

    /**
     * task-43: called from the HEAD of {@code ServerPlayNetworkHandler.onDisconnected}, before
     * vanilla removes/saves the player, so a void-isolated player is returned to their anchor
     * first (arbitrary client disconnect / network drop). Idempotent.
     */
    public void onPreDisconnectRestore(ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            // 26.4.1: onDisconnect HEAD may run on the netty thread for server-initiated
            // kick/timeout (and some abrupt closes). World/gamemode mutation off the server thread
            // throws IllegalStateException. Server-initiated disconnects are restored by disconnect()
            // right after the Disconnect packet is queued; for abrupt closes the reconnect rescue
            // path (refreshAnchor) moves a stale void playerdata back to the overworld. Defer here
            // to stay thread-safe.
            if (server != null && !server.isSameThread()) {
                try {
                    server.execute(() -> {
                        try {
                            onPreDisconnectRestore(player);
                        } catch (Throwable ignored) {
                            // reconnect rescue is the final fallback
                        }
                    });
                } catch (Throwable ignored) {
                    // server stopping: reconnect rescue covers the stored playerdata
                }
                return;
            }
            AuthSession s = sessions.get(player.getUUID());
            if (s != null) {
                s.isolationVoidDisconnecting = true;
                clearTitle(s, player);
                ProtectionManager.restoreFromVoid(s, player);
            }
        } catch (Throwable ignored) {
            // never let protection fault propagate into vanilla disconnect handling
        }
    }

    /** task-43: true when new / relocked unauthenticated episodes should use void isolation. */
    public boolean isVoidIsolationEnabled() {
        return IsolationPolicy.voidUsable(config.protocol.isolationMode,
                config.protection.safeSpawnEnabled, config.protection.inventoryBackupEnabled);
    }

    /**
     * task-76 P1-2: true while this locked player's pre-void outbound world data must be dropped
     * (join window before {@code isolationVoidActive=true}). Never filters explicit lockdown,
     * authenticated/returning players, players already in the void, exempt sessions, closed
     * sessions, or when the void dimension is missing / void entry failed (lockdown fallback).
     * Called from the send filter in {@code ServerCommonPacketListenerMixin} on the server thread
     * for every outbound packet.
     */
    public boolean shouldFilterPreVoidOutbound(ServerPlayer player) {
        if (player == null || config == null || server == null || !isVoidIsolationEnabled()) {
            return false;
        }
        AuthSession s = sessions.get(player.getUUID());
        if (s == null || s.isolationVoidDisconnecting) {
            return false;
        }
        boolean voidLoaded = false;
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            voidLoaded = id != null && server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) != null;
        } catch (Throwable ignored) {
            // treat as unavailable -> no filter (lockdown fallback)
        }
        boolean locked = s.state == AuthState.UNAUTHENTICATED || s.state == AuthState.AUTHENTICATING;
        boolean inVoidDim;
        try {
            inVoidDim = IsolationPolicy.isVoidDimension(player.level().dimension().identifier().toString());
        } catch (Throwable t) {
            inVoidDim = false;
        }
        return IsolationPolicy.shouldFilterPreVoidOutbound(true, voidLoaded, true, s.closed,
                s.isolationVoidActive, s.isolationVoidFailed, locked, inVoidDim);
    }

    /**
     * task-82 P2: true for the whole locked void episode (pre-void join window and while inside
     * unilogin:void): other players' player-list entries, other player info channels (team, bossbar,
     * scoreboard, other chat, join/leave messages) are suppressed. Authenticated players, explicit
     * lockdown, exempt sessions and void-failed lockdown fallbacks are never filtered.
     */
    public boolean shouldFilterLockedInfo(ServerPlayer player) {
        if (player == null || config == null || server == null || !isVoidIsolationEnabled()) {
            return false;
        }
        AuthSession s = sessions.get(player.getUUID());
        if (s == null || s.closed || s.isolationVoidFailed || s.isolationVoidDisconnecting) {
            return false;
        }
        boolean locked = s.state == AuthState.UNAUTHENTICATED || s.state == AuthState.AUTHENTICATING;
        if (!locked) {
            return false;
        }
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            return id != null && server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * task-82: restore the complete player list (Tab: all online players) after successful
     * authentication in void mode, because the locked episode only delivered the player's own entry.
     */
    public void resyncPlayerListAfterAuth(ServerPlayer player) {
        if (player == null || server == null || config == null || !isVoidIsolationEnabled()) {
            return;
        }
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            if (id == null || server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null) {
                return;
            }
            List<ServerPlayer> online = new ArrayList<>(server.getPlayerList().getPlayers());
            AuthSession s = sessions.get(player.getUUID());
            boolean bypass = s != null && s.isolationListSyncBypass;
            if (s != null) {
                s.isolationListSyncBypass = true;
            }
            try {
                if (online.isEmpty()) {
                    return;
                }
                player.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(online));
            } finally {
                if (s != null) {
                    s.isolationListSyncBypass = bypass;
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] player list resync after auth failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-82 follow-up (sec-auditor): Team / Scoreboard / BossBar packets are suppressed while a
     * locked void player is isolated, so after authentication re-send the current server state just
     * like vanilla PlayerManager.sendScoreboard + BossBarManager.onPlayerConnect do on join:
     * every team (createAddOrModifyPacket(team, true)), every objective's display/start-tracking
     * packets (26.4.1 ServerScoreboard.getStartTrackingPackets), every displayed slot, and all
     * custom boss bars for this player. Called on every auth success path.
     */
    public void resyncScoreboardAndBossBarsAfterAuth(ServerPlayer player) {
        if (player == null || server == null || config == null || !isVoidIsolationEnabled()) {
            return;
        }
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            if (id == null || server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null) {
                return;
            }
            ServerScoreboard sb = player.level() instanceof ServerLevel sl ? sl.getScoreboard() : null;
            if (sb != null) {
                for (PlayerTeam team : sb.getPlayerTeams()) {
                    player.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
                }
                java.util.Set<Objective> seen = new java.util.HashSet<>();
                for (Objective objective : sb.getObjectives()) {
                    if (objective != null && seen.add(objective)) {
                        for (var packet : sb.getStartTrackingPackets(objective)) {
                            player.connection.send(packet);
                        }
                    }
                }
                for (DisplaySlot slot : DisplaySlot.values()) {
                    Objective objective = sb.getDisplayObjective(slot);
                    if (objective != null) {
                        player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, objective));
                    }
                }
            }
            CustomBossEvents bbm = server.getCustomBossEvents();
            if (bbm != null) {
                try {
                    bbm.onPlayerConnect(player);
                } catch (Throwable ignored) {
                    // continue with direct resend below
                }
                // sec-auditor: CustomBossEvent.onPlayerConnect only sends add when the player was
                // newly added to its viewers set; a locked player was already a viewer when the
                // BossBar add packet was filtered, so onPlayerConnect is a no-op. Explicitly re-send
                // the add packet for every custom boss bar the player is currently a viewer of.
                for (CustomBossEvent bar : bbm.getEvents()) {
                    try {
                        if (bar != null && bar.getPlayers().contains(player)) {
                            player.connection.send(ClientboundBossEventPacket.createAddPacket(bar));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] scoreboard/bossbar resync after auth failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-231 (same source as 1.20.4-Forge task-219 / 1.21.1-Forge task-205): metadata-only
     * client-side pre-clear before the auth restore. Removes any team / score / objective /
     * display-slot / viewer-bossbar objects the client may already hold (join-time pre-existing
     * metadata or a previous episode), so the subsequent current-state create/add packets in
     * {@link #resyncScoreboardAndBossBarsAfterAuth(ServerPlayer)} never hit "already exists" /
     * "Requested creation of existing team". Deliberately does NOT touch the player list/Tab
     * (resyncPlayerListAfterAuth runs after this), does not call beginMetadataSync and never
     * mutates server-side state or bossbar viewer membership. Best-effort per item; runs on the
     * server thread inside finishAuthSuccess.
     */
    public void clearClientMetadataBeforeAuthRestore(ServerPlayer player) {
        if (player == null || server == null || config == null || !isVoidIsolationEnabled()) {
            return;
        }
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            if (id == null || server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null) {
                return;
            }
            ServerScoreboard sb = player.level() instanceof ServerLevel sl ? sl.getScoreboard() : null;
            if (sb != null) {
                for (PlayerTeam team : sb.getPlayerTeams()) {
                    try {
                        player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (Objective objective : sb.getObjectives()) {
                    try {
                        for (PlayerScoreEntry entry : sb.listPlayerScores(objective)) {
                            player.connection.send(new ClientboundResetScorePacket(
                                    entry.owner(), objective.getName()));
                        }
                    } catch (Throwable ignored) {
                        // best-effort score reset
                    }
                    try {
                        player.connection.send(new ClientboundSetObjectivePacket(
                                objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
                    } catch (Throwable ignored) {
                        // best-effort objective remove
                    }
                }
                for (DisplaySlot slot : DisplaySlot.values()) {
                    try {
                        player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, null));
                    } catch (Throwable ignored) {
                        // best-effort display slot clear
                    }
                }
            }
            CustomBossEvents bbm = server.getCustomBossEvents();
            if (bbm != null) {
                for (CustomBossEvent bar : bbm.getEvents()) {
                    try {
                        if (bar != null && bar.getPlayers().contains(player)) {
                            player.connection.send(
                                    ClientboundBossEventPacket.createRemovePacket(bar.getId()));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] pre-restore metadata clear failed: {}", t.getClass().getSimpleName());
        }
    }
    /**
     * task-82: /logout relock removes all other online players from the locked player's Tab (the
     * locked view only contains self again). Other-player info channels are dropped by the outbound
     * filter while locked; auth resync re-adds everyone.
     */
    public void hideOtherPlayersInList(ServerPlayer player) {
        if (player == null || server == null || config == null || !isVoidIsolationEnabled()) {
            return;
        }
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            if (id == null || server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null) {
                return;
            }
            List<UUID> others = new ArrayList<>();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p != null && !p.getUUID().equals(player.getUUID())) {
                    others.add(p.getUUID());
                }
            }
            if (!others.isEmpty()) {
                AuthSession s = sessions.get(player.getUUID());
                boolean bypass = s != null && s.isolationListSyncBypass;
                if (s != null) {
                    s.isolationListSyncBypass = true;
                }
                try {
                    player.connection.send(new ClientboundPlayerInfoRemovePacket(others));
                } finally {
                    if (s != null) {
                        s.isolationListSyncBypass = bypass;
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] hide other players on relock failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * task-97 (sync with 1.20.1-Fabric task-91): when an authenticated player is relocked
     * ({@code /logout}), the outbound filter only suppresses NEW Team/Scoreboard/BossBar packets;
     * metadata already delivered to the client during the authenticated phase (sidebar, teams,
     * command boss bars) would stay visible. Actively clear the client's metadata model while
     * locked (server-side state is NOT modified, so auth resync restores everything):
     *  - every team: {@code ClientboundSetPlayerTeamPacket.createRemovePacket(team)};
     *  - every objective: an explicit {@code ClientboundResetScorePacket(owner, objective)} per
     *    known score entry, then {@code ClientboundSetObjectivePacket(objective, METHOD_REMOVE)};
     *  - all 19 {@code DisplaySlot} values: {@code ClientboundSetDisplayObjectivePacket(slot, null)};
     *  - every custom boss bar this player is a viewer of:
     *    {@code ClientboundBossEventPacket.createRemovePacket(bar.getId())} (server-side viewers
     *    stay registered, so the auth resync re-adds the bar).
     * Runs under {@code isolationListSyncBypass} so the deliberate remove/clear packets pass the
     * locked-info filter; any new metadata packets while locked stay filtered. No-op when void
     * isolation is not effective (explicit lockdown).
     */
    public void clearScoreboardTeamBossBarForLocked(ServerPlayer player) {
        if (player == null || server == null || config == null || !isVoidIsolationEnabled()) {
            return;
        }
        try {
            Identifier id = Identifier.tryParse(IsolationPolicy.VOID_DIMENSION);
            if (id == null || server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null) {
                return;
            }
            AuthSession s = sessions.get(player.getUUID());
            boolean bypass = s != null && s.isolationListSyncBypass;
            if (s != null) {
                s.isolationListSyncBypass = true;
            }
            try {
                ServerScoreboard sb = player.level() instanceof ServerLevel sl ? sl.getScoreboard() : null;
                if (sb != null) {
                    for (PlayerTeam team : sb.getPlayerTeams()) {
                        try {
                            player.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
                        } catch (Throwable ignored) {
                            // best-effort per team
                        }
                    }
                    for (Objective objective : sb.getObjectives()) {
                        try {
                            for (PlayerScoreEntry entry : sb.listPlayerScores(objective)) {
                                player.connection.send(new ClientboundResetScorePacket(
                                        entry.owner(), objective.getName()));
                            }
                        } catch (Throwable ignored) {
                            // best-effort score reset
                        }
                        try {
                            player.connection.send(new ClientboundSetObjectivePacket(
                                    objective, ClientboundSetObjectivePacket.METHOD_REMOVE));
                        } catch (Throwable ignored) {
                            // best-effort objective remove
                        }
                    }
                    for (DisplaySlot slot : DisplaySlot.values()) {
                        try {
                            player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, null));
                        } catch (Throwable ignored) {
                            // best-effort display slot clear
                        }
                    }
                }
                CustomBossEvents bbm = server.getCustomBossEvents();
                if (bbm != null) {
                    for (CustomBossEvent bar : bbm.getEvents()) {
                        try {
                            if (bar != null && bar.getPlayers().contains(player)) {
                                player.connection.send(
                                        ClientboundBossEventPacket.createRemovePacket(bar.getId()));
                            }
                        } catch (Throwable ignored) {
                            // best-effort per bar
                        }
                    }
                }
            } finally {
                if (s != null) {
                    s.isolationListSyncBypass = bypass;
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] clear locked metadata failed: {}", t.getClass().getSimpleName());
        }
    }

    /** task-82: true while the server is intentionally sending a player-list resync/hide packet. */
    public boolean isIsolationListSyncBypass(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        AuthSession s = sessions.get(player.getUUID());
        return s != null && s.isolationListSyncBypass;
    }

    private void warnIsolationConfig() {
        if (IsolationPolicy.normalizeMode(config.protocol.isolationMode).equals(IsolationPolicy.MODE_VOID)
                && !isVoidIsolationEnabled()) {
            warnOnce("isolation-void-conflict",
                    "protocol.isolationMode=void is not supported together with protection.safeSpawn/inventoryBackup; using lockdown for those episodes");
        }
        if (isVoidIsolationEnabled()) {
            LOG.info("[UniLogin] isolationMode=void: unauthenticated players are isolated in {} (spectator, per-player spots)",
                    IsolationPolicy.VOID_DIMENSION);
        }
    }

    void warnOnce(String key, String message) {
        if (warnedOnce.add(key)) {
            LOG.warn("[UniLogin] {}", message);
        }
    }

    // ------------------------------------------------------------------ lifecycle

    public void onServerStarting(MinecraftServer ms) {
        this.server = ms;
        this.gameDir = ms.getServerDirectory();
        INSTANCE = this;
        this.stopping = false;
        Path cfgFile = gameDir.resolve("config/unilogin/config.json");
        UniLoginConfig.LoadResult lr = UniLoginConfig.load(cfgFile, null, false);
        for (String w : lr.warnings) {
            LOG.warn("[UniLogin] config: {}", w);
        }
        if (lr.error != null) {
            LOG.error("[UniLogin] config: {} (using built-in safe defaults)", lr.error);
        }
        this.config = lr.config;
        Log4jCommandFilter.installOrUpdate(this.config.commands);
        this.i18n = new I18n(config, gameDir, s -> LOG.warn("[UniLogin] {}", s), s -> LOG.error("[UniLogin] {}", s));
        this.audit = new AuditLog(config.audit, gameDir, s -> LOG.warn("[UniLogin] {}", s), s -> LOG.error("[UniLogin] {}", s));
        this.db = new Database(config.storage, s -> LOG.warn("[UniLogin] {}", s), s -> LOG.error("[UniLogin] {}", s));
        try {
            db.init();
            storageOk = true;
        } catch (Database.StorageException e) {
            storageOk = false;
            String storeType = config.storage.type;
            String safeReason = String.valueOf(e.getMessage()).replaceAll("(?i)(password|jdbc:[^\\s]+)", "<redacted>");
            LOG.error("[UniLogin] storage initialization failed (Fail-Closed: all authentication will be refused): type={} reason={}",
                    storeType, safeReason);
            if ("SQLITE".equals(storeType) || "H2".equals(storeType)) {
                // Embedded backends: log the cause chain (never any credentials) to make environment
                // problems diagnosable (driver/native loading, permissions, corrupt files).
                Throwable c = e.getCause();
                while (c != null && LOG.isWarnEnabled()) {
                    LOG.error("[UniLogin] storage cause: {}: {}", c.getClass().getName(),
                            String.valueOf(c.getMessage()).replaceAll("(?i)(password|jdbc:[^\\s]+)", "<redacted>"));
                    c = c.getCause();
                }
            }
            audit.log("SCHEMA_FAILURE", "ERROR", "SYSTEM", null, null, "storage_init", null, null, "ERROR",
                    e.code() == null ? "ERR_STORAGE_UNAVAILABLE" : e.code().symbol(),
                    Map.of("reasonCategory", "storage_init_failed"));
        }
        int authSize = config.threads.authPoolSize > 0 ? config.threads.authPoolSize
                : Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() / 2));
        int cryptoSize = config.threads.cryptoPoolSize > 0 ? config.threads.cryptoPoolSize
                : Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 4));
        this.authPool = new ThreadPoolExecutor(authSize, authSize, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(config.threads.authQueueCapacity), namedFactory("UniLogin-Auth-"),
                new ThreadPoolExecutor.AbortPolicy());
        this.cryptoPool = new ThreadPoolExecutor(cryptoSize, cryptoSize, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(config.threads.cryptoQueueCapacity), namedFactory("UniLogin-Crypto-"),
                new ThreadPoolExecutor.AbortPolicy());
        ApiRuntime.install(new Backend());
        loadSpiVerifiers();
        initialized = true;
        LOG.info("[UniLogin] Forge 26.4.1 initialized: spec 1.0 / protocol 1 / schema 1 / API 1.0.0; storage={} ({})",
                config.storage.type, storageOk ? "ready" : "FAIL-CLOSED");
    }

    private static ThreadFactory namedFactory(String prefix) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, prefix + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    private void loadSpiVerifiers() {
        try {
            for (PremiumVerifier v : ServiceLoader.load(PremiumVerifier.class)) {
                try {
                    ApiRuntime.registerVerifier(v);
                    LOG.info("[UniLogin] loaded PremiumVerifier SPI provider '{}'", v.id());
                } catch (Throwable t) {
                    LOG.warn("[UniLogin] ignoring invalid PremiumVerifier SPI provider: {}", t.getClass().getSimpleName());
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] ServiceLoader for PremiumVerifier unavailable: {}", t.getClass().getSimpleName());
        }
    }

    public void onServerStarted() {
        if (db != null && storageOk) {
            // initial lightweight maintenance
            try {
                authPool.execute(() -> {
                    try {
                        db.cleanupExpiredIpBans(System.currentTimeMillis(), config.bans.ip.windowSeconds * 1000L);
                    } catch (Throwable ignored) {
                        // non-fatal
                    }
                });
            } catch (RejectedExecutionException ignored) {
                // non-fatal
            }
        }
        lastMaintenanceAt = System.currentTimeMillis();
        // task-81 P2: CommandRegistrationCallback ran before config/INSTANCE existed; register
        // configured aliases (/l /reg /cp /ul ...) now that SERVER_STARTED has the config loaded.
        try {
            ForgeCommands.registerConfiguredAliases(server);
        } catch (Throwable t) {
            LOG.warn("[UniLogin] command alias registration after start failed: {}", t.getClass().getSimpleName());
        }
        warnIsolationConfig();
    }

    public void onServerStopping() {
        stopping = true;
        for (AuthSession s : sessions.values()) {
            if (s.state == AuthState.UNAUTHENTICATED || s.state == AuthState.AUTHENTICATING) {
                ServerPlayer p = playerOf(s);
                if (p != null) {
                    if (s.hello) {
                        send(s, new Messages.Kick(ResultCode.ERR_SHUTTING_DOWN.code(), 0));
                    }
                    disconnect(p, "unilogin.kick.shuttingDown", Map.of());
                }
            }
        }
        if (authPool != null) {
            authPool.shutdown();
            try {
                if (!authPool.awaitTermination(Math.min(3000, config.storage.shutdownDrainTimeoutMs), TimeUnit.MILLISECONDS)) {
                    authPool.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                authPool.shutdownNow();
            }
        }
        if (cryptoPool != null) {
            cryptoPool.shutdownNow();
        }
        if (db != null) {
            try {
                db.shutdown();
            } catch (Throwable t) {
                LOG.warn("[UniLogin] storage shutdown problem: {}", t.getClass().getSimpleName());
            }
        }
        if (audit != null) {
            try {
                audit.close();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        ApiRuntime.uninstall();
        initialized = false;
        LOG.info("[UniLogin] stopped; sessions cleared={}", sessions.size());
    }

    public void onServerStopped() {
        sessions.clear();
        pendingPurges.clear();
        INSTANCE = null;
    }

    ServerPlayer playerOf(AuthSession s) {
        return server == null ? null : server.getPlayerList().getPlayer(s.playerId);
    }

    // ------------------------------------------------------------------ join / leave

    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    /** Returns true for modded/loader FakePlayer entities that must bypass interactive login. */
    static boolean isFakePlayer(ServerPlayer player) {
        if (player == null) {
            return true;
        }
        for (Class<?> c = player.getClass(); c != null && c != ServerPlayer.class; c = c.getSuperclass()) {
            if (c.getSimpleName().contains("FakePlayer") || c.getName().equals("carpet.patches.EntityPlayerMPFake")) {
                return true;
            }
        }
        return false;
    }

    /**
     * H-06: invoked from {@code PlayerManagerMixin} inside {@code PlayerList.placeNewPlayer} right
     * before {@code updateEntireScoreboard} and {@code resumeFlushing()}. Registers the initial
     * locked {@link AuthSession} early so pre-void and locked-info outbound filters suppress
     * initial scoreboard, Tab, world chunk/entity, and bossbar packets. Exempt joins (online-mode
     * dormancy, disabled LAN auth, LAN host bypass, FakePlayers) are deliberately skipped so they
     * never lose initial packets.
     */
    public void onPreJoinLock(ServerPlayer player) {
        if (server == null || stopping || config == null || player == null || isFakePlayer(player)) {
            return;
        }
        UUID uuid = player.getUUID();
        String name = player.getGameProfile() == null ? null : player.getGameProfile().name();
        if (uuid == null || !validUsername(name)) {
            return;
        }
        if (isLoginExempt(server, player.getGameProfile())) {
            return;
        }
        String offlineUuid = offlineUuid(name);
        boolean offlineArrival = uuid.equals(ZERO_UUID) || uuid.toString().equals(offlineUuid);
        AuthSession pre = new AuthSession(uuid, name, offlineUuid, offlineArrival);
        pre.preJoinRegistered = true;
        AuthSession existing = sessions.putIfAbsent(uuid, pre);
        if (existing != null && existing.closed) {
            sessions.put(uuid, pre);
        }
    }

    /** Only a published integrated world can opt into LAN authentication. */
    private boolean isLoginExempt(MinecraftServer current, com.mojang.authlib.GameProfile profile) {
        UniLoginConfig cfg = config;
        boolean dedicated = current.isDedicatedServer();
        boolean published = !dedicated && current.isPublished();
        boolean owner = published && cfg.lan.authEnabled && cfg.lan.hostBypass && profile != null
                && current.isSingleplayerOwner(new net.minecraft.server.players.NameAndId(profile));
        return LoginExemptionPolicy.isExempt(dedicated, current.usesAuthentication(), cfg.auth.enableInOnlineMode,
                published, cfg.lan.authEnabled, cfg.lan.hostBypass, owner);
    }

    public void onJoin(ServerPlayer player) {
        if (isFakePlayer(player) || player.connection == null) {
            LOG.debug("[UniLogin] ignoring FakePlayer join: {}", player == null ? "null" : player.getClass().getName());
            return;
        }
        if (server == null || stopping) {
            disconnect(player, "unilogin.kick.shuttingDown", Map.of());
            return;
        }
        UUID uuid = player.getUUID();
        String name = player.getGameProfile().name();
        if (!validUsername(name)) {
            LOG.warn("[UniLogin] rejecting connection with invalid username");
            disconnect(player, "unilogin.kick.internalError", Map.of());
            return;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        String offlineUuid = offlineUuid(name);
        boolean offlineArrival = uuid == null || uuid.equals(ZERO_UUID) || uuid.toString().equals(offlineUuid);
        LOG.debug("[UniLogin][diag] onJoin user={} uuid={} offlineArrival={} onlineMode={} remote={}",
                name, uuid, offlineArrival, server.usesAuthentication(), server.isDedicatedServer());
        AuthSession existing = sessions.get(uuid);
        AuthSession session;
        if (existing != null && existing.preJoinRegistered && !existing.closed && name.equals(existing.username)) {
            session = existing;
            session.preJoinRegistered = false;
        } else {
            session = new AuthSession(uuid, name, offlineUuid, offlineArrival);
            // Remove any stale state for the same key (defensive; anti-dup runs before join).
            AuthSession old = sessions.put(uuid, session);
            if (old != null) {
                closeSession(old, "replaced");
            }
        }

        if (isLoginExempt(server, player.getGameProfile())) {
            session.state = AuthState.EXEMPT;
            return;
        }
        if (stopping) {
            sessions.remove(uuid);
            disconnect(player, "unilogin.kick.shuttingDown", Map.of());
            return;
        }
        session.remainingAttempts = config.auth.maxFailuresPerConnection;
        long now = System.currentTimeMillis();
        session.authDeadline = now + config.protocol.authTimeoutSeconds * 1000L;
        session.connectedAt = now;
        session.graceDeadline = now + config.protocol.noClientGraceTicks * 50L;
        String ipRaw = player.getIpAddress();
        String ipNorm = IpUtil.normalize(ipRaw);
        session.ip = ipNorm != null ? ipNorm : (ipRaw == null ? "127.0.0.1" : ipRaw);
        session.ipConfirmed = IpUtil.isConfirmedClientIp(ipRaw, config.proxy.mode, config.proxy::isTrustedProxy);
        session.ipSessionAllowed = config.session.ipSession.enabled && session.ipConfirmed;
        session.ipBanAllowed = config.bans.ip.enabled && session.ipConfirmed;
        session.ipRegLimitAllowed = session.ipConfirmed;
        if (!"NONE".equals(config.proxy.mode)) {
            warnOnce("proxy-unsupported", "proxy.mode=" + config.proxy.mode
                    + " is not implemented. IP sessions, bans and registration limits are disabled.");
        } else if (!session.ipConfirmed) {
            warnOnce("ip-unconfirmed", "IP features disabled for connections without a confirmed client address");
        }
        session.strongPremium = computeStrongPremium(player, session);

        // Lock the player immediately (protection is active from the first tick).
        ProtectionManager.onLock(session, player);
        // H-06 defense-in-depth alongside PlayerManagerMixin pre-join lock: hide other online
        // players from Tab and clear any pre-existing scoreboard/team/bossbar state.
        hideOtherPlayersInList(player);
        clearScoreboardTeamBossBarForLocked(player);

        if (!storageOk || db == null || !db.isReady()) {
            emitFailure(session, 28, AuthMethod.PASSWORD, 0, 0);
            disconnect(player, "unilogin.kick.storageUnavailable", Map.of());
            sessions.remove(uuid);
            return;
        }
        try {
            authPool.execute(() -> {
                try {
                    KeyPair kp = ProtocolCrypto.generateRsaKeyPair();
                    Database.AccountRecord byUuid = offlineArrival ? null : db.findAccountByUuid(uuid.toString());
                    Database.AccountRecord byName = db.findAccountByUsernameLower(lower);
                    long ipBanUntil = session.ipBanAllowed ? db.findIpBanUntil(session.ip) : 0L;
                    // pending_restore is read on the auth worker (never on the main thread); an
                    // existing row is authoritative and is validated/parsed here.
                    RestoreLoad restoreLoad = loadPendingRestore(session.playerKey(), byUuid, byName, System.currentTimeMillis());
                    server.execute(() -> onPrepared(session, kp, byUuid, byName, restoreLoad, ipBanUntil));
                } catch (Throwable t) {
                    server.execute(() -> {
                        if (sessions.get(uuid) != session) {
                            return;
                        }
                        LOG.error("[UniLogin] join preparation failed for {}: {}: {}", name, t.getClass().getName(), String.valueOf(t.getMessage()));
                        emitFailure(session, 28, AuthMethod.PASSWORD, 0, 0);
                        disconnect(playerOf(session), "unilogin.kick.storageUnavailable", Map.of());
                        closeSession(session, "prepare-failed");
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            LOG.warn("[UniLogin] auth pool saturated at join; rejecting {}", name);
            emitFailure(session, 13, AuthMethod.PASSWORD, 0, 0);
            disconnect(player, "unilogin.kick.storageUnavailable", Map.of());
            sessions.remove(uuid);
        }
    }

    private static boolean validUsername(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) {
            return false;
        }
        if (name.toLowerCase(Locale.ROOT).length() > 32) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    static String offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private boolean computeStrongPremium(ServerPlayer player, AuthSession session) {
        if (LoginExemptionPolicy.onlineModeVerifiesIdentity(server.isDedicatedServer(),
                server.usesAuthentication(), config.auth.enableInOnlineMode)) {
            return true;
        }
        if (session.offlineArrival) {
            return false;
        }
        if (config.premium.trueuuidEnabled) {
            try {
                PremiumStatus st = TrueUuidBridge.status(player, session.playerId, session.username);
                if (st.isPremium()) {
                    return true;
                }
            } catch (Throwable t) {
                LOG.debug("[UniLogin] TrueUUID probe error: {}", t.getClass().getSimpleName());
            }
        }
        for (PremiumVerifier v : ApiRuntime.verifiers()) {
            try {
                PremiumStatus st = v.getStatus(session.playerId, session.username);
                if (st != null && st.isPremium()) {
                    return true;
                }
            } catch (Throwable t) {
                LOG.debug("[UniLogin] PremiumVerifier '{}' failed: {}", safeId(v), t.getClass().getSimpleName());
            }
        }
        if (config.premium.trustNonOfflineUuidAsPremium && session.incomingUuid != null && session.incomingUuid.version() == 4) {
            if (config.premium.requireSignedTextures) {
                warnOnce("signed-textures-unsupported",
                        "premium.requireSignedTextures=true but Mojang texture signature verification is unavailable; heuristic premium disabled (Fail-Closed)");
                return false;
            }
            return true;
        }
        return false;
    }

    private static String safeId(PremiumVerifier v) {
        try {
            return v.id();
        } catch (Throwable t) {
            return "?";
        }
    }

    public void onDisconnect(ServerPlayer player) {
        // Hardening: onDisconnect may run off the server thread (Fabric DISCONNECT / abrupt closes
        // run on the Netty thread). World/gamemode mutation is only safe on the server thread, so
        // defer the whole handler there and return (mirrors 1.21.11-Fabric).
        if (server != null && !server.isSameThread()) {
            try {
                server.execute(() -> onDisconnect(player));
            } catch (Throwable ignored) {
                // server stopping: reconnect rescue covers the stored playerdata
            }
            return;
        }
        // task-43: best-effort restore before session state is dropped (also handled at the mixin
        // HEAD of onDisconnected and in disconnect(), before vanilla saves/removes the player).
        AuthSession existing = sessions.get(player.getUUID());
        if (existing != null) {
            try {
                existing.isolationVoidDisconnecting = true;
                ProtectionManager.clearBlindnessIfApplied(existing, player);
                clearTitle(existing, player);
                ProtectionManager.restoreFromVoid(existing, player);
            } catch (Throwable ignored) {
                // best-effort
            }
        }
        AuthSession s = sessions.remove(player.getUUID());
        if (s != null) {
            closeSession(s, "disconnect");
        }
    }

    private void closeSession(AuthSession s, String reason) {
        s.closed = true;
        s.ledger.clear();
        s.currentNonce = null;
        s.rsa = null;
        s.inFlight = false;
        s.attemptToken++;
        s.reminderActive = false;
        s.titleShown = false;
        s.titleForm = -1;
        s.titleSeconds = -1;
        s.titleAttempts = -1;
        s.isolationVoidActive = false;
        s.isolationVoidFailed = false;
        s.isolationVoidDisconnecting = false;
        s.isolationListSyncBypass = false;
        s.isolationReturnDim = null;
        s.isolationReturnGameMode = null;
        s.anchored = false;
        // In-memory recovery view only; the authoritative row remains in unilogin_pending_restore
        // unless a successful recovery already consumed it.
        s.restoreArmed = false;
        s.restoreRow = null;
        s.restoreInventory = null;
        sessions.remove(s.playerId, s);
    }

    // ------------------------------------------------------------------ resolution

    private void recordPendingMigration(String lower, String uuid, long now) {
        long ttlMs = config.premium.pendingTtlMinutes * 60_000L;
        pendingMigrations.entrySet().removeIf(e -> now - e.getValue().seenAt > ttlMs);
        if (pendingMigrations.size() >= 1024) {
            // evict the oldest entry
            String oldestKey = null;
            long oldest = Long.MAX_VALUE;
            for (Map.Entry<String, PendingMigration> e : pendingMigrations.entrySet()) {
                if (e.getValue().seenAt < oldest) {
                    oldest = e.getValue().seenAt;
                    oldestKey = e.getKey();
                }
            }
            if (oldestKey != null) {
                pendingMigrations.remove(oldestKey);
            }
        }
        pendingMigrations.put(lower, new PendingMigration(uuid, now));
    }

    PendingMigration pendingMigration(String lower, long now) {
        PendingMigration pm = pendingMigrations.get(lower);
        if (pm == null) {
            return null;
        }
        long ttlMs = config.premium.pendingTtlMinutes * 60_000L;
        if (now - pm.seenAt > ttlMs) {
            pendingMigrations.remove(lower, pm);
            return null;
        }
        return pm;
    }

    private Resolution resolve(AuthSession s, Database.AccountRecord byUuid, Database.AccountRecord byName, long now) {
        Resolution r = new Resolution();
        r.strong = s.strongPremium;
        boolean strong = s.strongPremium;
        if (s.offlineArrival) {
            if (byName != null) {
                if ("OFFLINE".equals(byName.authSource)) {
                    r.account = byName;
                    if (s.ipSessionAllowed && config.session.ipSession.enabled
                            && !ipRevocations.blocks(byName.id, byName.sessionEpoch, now)
                            && s.ip != null && s.ip.equals(byName.sessionIp)
                            && byName.sessionExpireTime > now && byName.banUntil <= now) {
                        r.kind = R_AUTO;
                        r.ipSessionRenew = true;
                    } else {
                        r.kind = R_OFFLINE_LOGIN;
                    }
                } else {
                    r.kind = R_KICK;
                    r.kickCode = ResultCode.ERR_IDENTITY_CONFLICT;
                    r.kickKey = "unilogin.kick.premiumBoundOffline";
                    r.conflictAction = "premium_bound_offline";
                    r.account = byName;
                }
            } else {
                r.kind = R_OFFLINE_NEW;
            }
            return r;
        }
        if (byUuid != null) {
            Database.AccountRecord a = byUuid;
            r.account = a;
            boolean nameMatches = a.usernameLower.equals(s.usernameLower);
            if (!nameMatches) {
                if (!strong || !("PREMIUM_VERIFIED".equals(a.authSource) || "UNKNOWN".equals(a.authSource))) {
                    r.kind = R_KICK;
                    r.kickCode = ResultCode.ERR_IDENTITY_CONFLICT;
                    r.kickKey = "unilogin.kick.identityConflict";
                    r.conflictAction = "rename_conflict";
                    return r;
                }
                if (byName != null && byName.id != a.id) {
                    r.kind = R_KICK;
                    r.kickCode = ResultCode.ERR_IDENTITY_CONFLICT;
                    r.kickKey = "unilogin.kick.identityConflict";
                    r.conflictAction = "rename_conflict";
                    return r;
                }
                r.rename = true;
                r.renameLower = s.usernameLower;
                r.renameCanonical = s.username;
                r.renameOffline = s.offlineUuid;
                if (strong && "UNKNOWN".equals(a.authSource)) {
                    r.upgradePremium = true;
                }
            } else if (strong && "UNKNOWN".equals(a.authSource)) {
                r.upgradePremium = true;
            }
            if (strong) {
                switch (config.premium.policy) {
                    case "PREMIUM_OPTIONAL":
                        if (a.passwordHash == null) {
                            r.kind = R_AUTO;
                        } else {
                            r.kind = R_PASSWORD;
                        }
                        break;
                    case "REQUIRE_ALL":
                        if (a.passwordHash == null) {
                            r.kind = R_FIRST_PASSWORD;
                        } else {
                            r.kind = R_PASSWORD;
                        }
                        break;
                    case "PREMIUM_AUTO_PASS":
                    default:
                        r.kind = R_AUTO;
                        break;
                }
            } else {
                if (a.passwordHash != null && ("PREMIUM_VERIFIED".equals(a.authSource) || "UNKNOWN".equals(a.authSource))) {
                    r.kind = R_PASSWORD;
                } else {
                    r.kind = R_KICK;
                    r.kickCode = ResultCode.ERR_IDENTITY_CONFLICT;
                    r.kickKey = "unilogin.kick.identityConflict";
                    r.conflictAction = "no_credential";
                }
            }
            return r;
        }
        if (byName != null) {
            r.account = byName;
            if (byName.uuid == null) {
                recordPendingMigration(s.usernameLower, s.incomingUuid.toString(), now);
                if ("DENY_CONFLICT".equals(config.premium.conflictPolicy)) {
                    r.kind = R_KICK;
                    r.kickCode = ResultCode.ERR_IDENTITY_CONFLICT;
                    r.kickKey = "unilogin.kick.identityConflict";
                    r.conflictAction = "deny_conflict";
                } else {
                    r.kind = R_MIGRATE;
                    r.bindUuid = s.incomingUuid.toString();
                    if (!byName.usernameLower.equals(s.usernameLower)) {
                        if (byUuid == null) {
                            r.rename = true;
                            r.renameLower = s.usernameLower;
                            r.renameCanonical = s.username;
                            r.renameOffline = s.offlineUuid;
                        }
                    }
                    r.upgradePremium = strong;
                }
            } else {
                recordPendingMigration(s.usernameLower, s.incomingUuid.toString(), now);
                r.kind = R_KICK;
                r.kickCode = ResultCode.ERR_IDENTITY_CONFLICT;
                r.kickKey = "unilogin.kick.identityConflict";
                r.conflictAction = "uuid_conflict";
            }
            return r;
        }
        if (strong) {
            r.kind = R_AUTO_PROVISION;
        } else {
            r.kind = R_UNKNOWN_NEW;
        }
        return r;
    }

    // ------------------------------------------------------------------ prepared (after async load)

    private void onPrepared(AuthSession s, KeyPair kp, Database.AccountRecord byUuid, Database.AccountRecord byName,
                            RestoreLoad restoreLoad, long ipBanUntil) {
        if (sessions.get(s.playerId) != s || s.closed) {
            return;
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            closeSession(s, "gone");
            return;
        }
        s.rsa = kp;
        long now = System.currentTimeMillis();
        // Fabric JOIN fires before vanilla finishes placing the player; refresh the protection
        // anchor now that the join is complete (main thread, before Challenge dispatch).
        if (s.anchored && s.state == AuthState.UNAUTHENTICATED) {
            ProtectionManager.refreshAnchor(s, player);
        }
        LOG.debug("[UniLogin][diag] onPrepared user={} state={} hello={} player={} flags[safeSpawn={},inventoryBackup={}]",
                s.username, s.state, s.hello, player.getUUID(), config.protection.safeSpawnEnabled,
                config.protection.inventoryBackupEnabled);
        if (s.authDeadline <= 0) {
            s.authDeadline = now + config.protocol.authTimeoutSeconds * 1000L;
        }
        if (now >= s.authDeadline) {
            // already timed out
            timeoutSession(s, player);
            return;
        }
        // Ban checks before any Challenge (ipBanUntil was fetched off-thread in onJoin).
        Database.AccountRecord bannedAcc = byUuid != null ? byUuid : byName;
        if (bannedAcc != null && bannedAcc.banUntil > now) {
            long rem = bannedAcc.banUntil - now;
            emitFailure(s, 23, AuthMethod.PASSWORD, 0, rem);
            if (s.hello) {
                send(s, new Messages.Kick(ResultCode.ERR_ACCOUNT_TEMP_BANNED.code(), rem));
            }
            disconnect(player, "unilogin.kick.accountTempBanned", minutesArgs(rem));
            closeSession(s, "banned");
            return;
        }
        if (s.ipBanAllowed && ipBanUntil > now) {
            long rem = ipBanUntil - now;
            emitFailure(s, 24, AuthMethod.PASSWORD, 0, rem);
            if (s.hello) {
                send(s, new Messages.Kick(ResultCode.ERR_IP_TEMP_BANNED.code(), rem));
            }
            disconnect(player, "unilogin.kick.ipTempBanned", minutesArgs(rem));
            closeSession(s, "ip-banned");
            return;
        }
        Resolution res = resolve(s, byUuid, byName, now);
        s.account = res.account;
        LOG.debug("[UniLogin][diag] resolved user={} kind={} byUuid={} byName={} accountId={}", s.username, res.kind,
                byUuid != null, byName != null, res.account == null ? null : res.account.id);

        // ------------------------------------------------------------------ pending_restore / safeSpawn / inventoryBackup
        boolean willKickAtPrepare = res.kind == R_KICK
                || ((res.kind == R_FIRST_PASSWORD || res.kind == R_OFFLINE_NEW || res.kind == R_UNKNOWN_NEW)
                && !config.registration.allowRegistration);
        if (willKickAtPrepare) {
            // No challenge will be issued and no recovery row is created for a connection that is
            // rejected during entry (bans/conflicts/registration-disabled).
            finishPrepared(s, player, res);
            return;
        }
        RestoreLoad rl = restoreLoad == null ? new RestoreLoad() : restoreLoad;
        if (rl.row != null) {
            // Existing row is authoritative: never overwrite or re-serialize it.
            if (rl.validationError != null) {
                restoreFailBeforeChallenge(s, player, rl.validationError);
                return;
            }
            if (!applyExistingRestore(s, player, rl)) {
                return; // restoreFailBeforeChallenge already kicked/closed
            }
            finishPrepared(s, player, res);
            return;
        }
        if (config.protection.inventoryBackupEnabled || config.protection.safeSpawnEnabled) {
            beginRestorePersist(s, player, res);
            return;
        }
        finishPrepared(s, player, res);
    }

    /**
     * Resolution handling + Challenge dispatch, executed once restore preparation is complete.
     */
    private void finishPrepared(AuthSession s, ServerPlayer player, Resolution res) {
        if (sessions.get(s.playerId) != s || s.closed) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now >= s.authDeadline) {
            timeoutSession(s, player);
            return;
        }
        switch (res.kind) {
            case R_KICK: {
                String action = res.conflictAction == null ? "deny_conflict" : res.conflictAction;
                String target = res.account != null ? res.account.usernameCanonical : s.username;
                audit.log("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, s.ip, action, target,
                        s.incomingUuid == null ? null : s.incomingUuid.toString(), "DENIED", "ERR_IDENTITY_CONFLICT",
                        Map.of("policy", config.premium.conflictPolicy, "username", s.username,
                                "incomingUuid", s.incomingUuid == null ? "" : s.incomingUuid.toString()));
                emitFailure(s, 27, AuthMethod.PASSWORD, res.account == null ? 0 : res.account.failedAttempts, 0);
                disconnect(player, res.kickKey == null ? "unilogin.kick.identityConflict" : res.kickKey, Map.of());
                closeSession(s, "identity-conflict");
                return;
            }
            case R_AUTO:
            case R_AUTO_PROVISION: {
                if (res.ipSessionRenew && (!config.session.ipSession.enabled
                        || res.account.sessionExpireTime <= now
                        || ipRevocations.blocks(res.account.id, res.account.sessionEpoch, now))) {
                    // A delayed IP attempt must never turn into premium authentication.
                    res.kind = R_OFFLINE_LOGIN;
                    res.ipSessionRenew = false;
                    break;
                }
                runAuto(s, res);
                return;
            }
            case R_FIRST_PASSWORD: {
                if (!config.registration.allowRegistration) {
                    emitFailure(s, 21, AuthMethod.PASSWORD, 0, 0);
                    disconnect(player, "unilogin.kick.registerDisabled", Map.of());
                    closeSession(s, "register-disabled");
                    return;
                }
                break;
            }
            case R_OFFLINE_NEW:
            case R_UNKNOWN_NEW: {
                if (!config.registration.allowRegistration) {
                    disconnect(player, "unilogin.kick.registerDisabled", Map.of());
                    closeSession(s, "register-disabled");
                    return;
                }
                break;
            }
            case R_MIGRATE: {
                if (res.bindUuid != null) {
                    s.account = res.account;
                }
                break;
            }
            default:
                break;
        }
        if (res.kind == R_OFFLINE_NEW || res.kind == R_UNKNOWN_NEW || res.kind == R_FIRST_PASSWORD) {
            s.currentForm = ProtocolConstants.FORM_REGISTER;
        } else {
            s.currentForm = ProtocolConstants.FORM_LOGIN;
        }
        s.mode = 0;
        s.hello = false;
        s.graceDeadline = now + config.protocol.noClientGraceTicks * 50L;
        s.reminderActive = false;
        s.titleShown = false;
        s.titleForm = -1;
        sendChallenge(s);
    }

    // ------------------------------------------------------------------ pending_restore / safeSpawn / inventoryBackup runtime

    /** Result of loading/validating an existing pending_restore row on the auth worker. */
    static final class RestoreLoad {
        Database.PendingRestore row;
        String validationError; // null when no row or the row is valid
        CompoundTag parsed;     // parsed NBT root when the row contains a valid backup
    }

    /** Result of persisting a new pending_restore row (or validating a raced existing row). */
    static final class PersistResult {
        final Database.PendingRestore row;
        final String error; // stable reason category, null on success
        final CompoundTag parsed;

        PersistResult(Database.PendingRestore row, String error, CompoundTag parsed) {
            this.row = row;
            this.error = error;
            this.parsed = parsed;
        }
    }

    /** Runs on the auth worker: read the player's row, backfill account_id, validate sha/format and parse the backup. */
    private RestoreLoad loadPendingRestore(String playerKey, Database.AccountRecord byUuid,
                                           Database.AccountRecord byName, long now) throws Database.StorageException {
        RestoreLoad r = new RestoreLoad();
        Database.PendingRestore row = db.findPendingRestore(playerKey);
        if (row == null) {
            return r;
        }
        Database.AccountRecord known = byUuid != null ? byUuid : byName;
        if (row.accountId == null && known != null) {
            Database.PendingRestore updated = db.backfillPendingRestoreAccount(playerKey, known.id, now);
            if (updated != null) {
                row = updated;
            }
        }
        r.row = row;
        r.validationError = validateAndParse(row, r);
        return r;
    }

    /** Validates format/sha and parses the NBT backup of a row into {@code r.parsed}; returns a category or null. */
    private static String validateAndParse(Database.PendingRestore row, RestoreLoad r) {
        String err = RestoreCodec.validate(row.backupFormat, row.inventoryBackup, row.backupSha256);
        if (err != null) {
            return err;
        }
        if (row.inventoryBackup == null) {
            return null; // position-only row
        }
        try {
            byte[] raw = RestoreCodec.gunzip(row.inventoryBackup, RestoreCodec.MAX_RAW_BYTES);
            CompoundTag root;
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw))) {
                root = NbtIo.read(in);
            }
            if (root == null) {
                return "deserialize_failed";
            }
            // Note: NbtCompound.getList(key, type) expects the list's *held* element type
            // (COMPOUND_TYPE here); passing LIST_TYPE silently returns an empty list in 1.20.1.
            Tag invTag = root.get("inventory");
            if (!(invTag instanceof ListTag invList)
                    || (!invList.isEmpty() && !(invList.get(0) instanceof CompoundTag))) {
                return "deserialize_failed";
            }
            r.parsed = root;
            return null;
        } catch (Throwable t) {
            return "deserialize_failed";
        }
    }

    /** Main-thread: configures the session from an existing authoritative row and applies join-time actions. */
    private boolean applyExistingRestore(AuthSession s, ServerPlayer player, RestoreLoad rl) {
        s.restoreArmed = true;
        s.restoreRow = rl.row;
        s.restoreInventory = rl.parsed;
        if (config.protection.inventoryBackupEnabled && rl.row.inventoryBackup != null) {
            clearOnlineInventory(player);
            LOG.info("[UniLogin] pending_restore reused for {}: inventory cleared for staged restore", s.username);
        }
        if (config.protection.safeSpawnEnabled) {
            if (!teleportToSafeSpawn(s, player)) {
                restoreFailBeforeChallenge(s, player, "teleport_failed");
                return false;
            }
            LOG.info("[UniLogin] pending_restore reused for {}: moved to safe spawn (original position retained)", s.username);
        }
        return true;
    }

    /** Main-thread: captures original state and clears inventory, then persists the row asynchronously (FULL sync). */
    private void beginRestorePersist(AuthSession s, ServerPlayer player, Resolution res) {
        final boolean backup = config.protection.inventoryBackupEnabled;
        final boolean safe = config.protection.safeSpawnEnabled;
        final long now = System.currentTimeMillis();
        final String dim = s.anchorDimension != null ? s.anchorDimension
                : player.level().dimension().identifier().toString();
        final double ax = s.anchorX;
        final double ay = s.anchorY;
        final double az = s.anchorZ;
        final float ayaw = s.anchorYaw;
        final float apitch = s.anchorPitch;
        final Long accountId = res.account == null ? null : res.account.id;
        byte[] raw = null;
        if (backup) {
            try {
                raw = serializeInventory(player);
            } catch (Throwable t) {
                restoreFailBeforeChallenge(s, player, "serialize_failed");
                return;
            }
        }
        final byte[] fraw = raw;
        final String fplayerKey = s.playerKey();
        try {
            authPool.execute(() -> {
                PersistResult pr;
                try {
                    byte[] gz = null;
                    String sha = null;
                    if (fraw != null) {
                        gz = RestoreCodec.gzip(fraw);
                        sha = RestoreCodec.sha256Hex(gz);
                    }
                    Database.PendingRestore row = new Database.PendingRestore(fplayerKey, accountId, dim, ax, ay, az,
                            ayaw, apitch, gz, gz == null ? null : RestoreCodec.FORMAT, sha, now, now);
                    Database.PendingRestore stored = db.insertPendingRestoreIfAbsent(row);
                    if (stored == null) {
                        pr = new PersistResult(null, "persist_failed", null);
                    } else {
                        RestoreLoad tmp = new RestoreLoad();
                        String err = validateAndParse(stored, tmp);
                        pr = new PersistResult(stored, err, tmp.parsed);
                    }
                } catch (Database.StorageException e) {
                    pr = new PersistResult(null, "persist_failed", null);
                } catch (Throwable t) {
                    pr = new PersistResult(null, "persist_failed", null);
                }
                final PersistResult fpr = pr;
                server.execute(() -> afterRestorePersisted(s, player, res, fpr, backup, safe));
            });
        } catch (RejectedExecutionException e) {
            restoreFailBeforeChallenge(s, player, "queue_rejected");
        }
    }

    /** Main-thread: applies join-time actions after the row is durable (or aborts Fail-Closed). */
    private void afterRestorePersisted(AuthSession s, ServerPlayer player, Resolution res, PersistResult pr,
                                       boolean backup, boolean safe) {
        if (sessions.get(s.playerId) != s || s.closed) {
            return;
        }
        if (pr.error != null || pr.row == null) {
            restoreFailBeforeChallenge(s, player, pr.error == null ? "persist_failed" : pr.error);
            return;
        }
        s.restoreArmed = true;
        s.restoreRow = pr.row;
        s.restoreInventory = pr.parsed;
        if (backup && pr.row.inventoryBackup != null) {
            clearOnlineInventory(player);
        }
        if (safe) {
            if (!teleportToSafeSpawn(s, player)) {
                restoreFailBeforeChallenge(s, player, "teleport_failed");
                return;
            }
        }
        LOG.info("[UniLogin] pending_restore persisted for {} (backup={}, safeSpawn={}, rowUpdatedAt={})",
                s.username, pr.row.inventoryBackup != null, safe, pr.row.updatedAt);
        finishPrepared(s, player, res);
    }

    /** Serializes the full online inventory (36 main slots + all equipment slots + cursor) into an uncompressed NBT compound. */
    private static byte[] serializeInventory(ServerPlayer player) throws IOException {
        // 26.4.1 stores the 36 main slots in Inventory.items and armor/offhand/body/saddle in
        // LivingEntity.equipment; Inventory.clearContent() clears both, so both MUST be backed up.
        TagValueOutput view = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, player.level().registryAccess());
        view.putInt("version", 1);
        player.getInventory().save(view.list("inventory", ItemStackWithSlot.CODEC));
        EntityEquipment eq = new EntityEquipment();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot == EquipmentSlot.MAINHAND) {
                continue; // mainhand is already captured inside the 36-slot inventory list
            }
            ItemStack stack = player.getItemBySlot(slot);
            if (stack != null && !stack.isEmpty()) {
                eq.set(slot, stack.copy());
            }
        }
        if (!eq.isEmpty()) {
            view.store("equipment", EntityEquipment.CODEC, eq);
        }
        ItemStack cursor = player.containerMenu == null ? ItemStack.EMPTY : player.containerMenu.getCarried();
        if (cursor != null && !cursor.isEmpty()) {
            view.store("cursor", ItemStack.CODEC, cursor);
        }
        CompoundTag root = view.buildResult();
        ByteArrayOutputStream bos = new ByteArrayOutputStream(1024);
        try (DataOutputStream out = new DataOutputStream(bos)) {
            NbtIo.write(root, out);
        }
        return bos.toByteArray();
    }

    /** Clears the online inventory WITHOUT dropping items (the durable snapshot is the only copy). */
    private static void clearOnlineInventory(ServerPlayer player) {
        try {
            if (player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
        } catch (Throwable ignored) {
            // protection tick also closes non-default containers
        }
        try {
            player.getInventory().clearContent();
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            player.inventoryMenu.setCarried(ItemStack.EMPTY);
        } catch (Throwable ignored) {
            // ignore
        }
        try {
            player.getInventory().setChanged();
            player.inventoryMenu.sendAllDataToRemote();
            player.inventoryMenu.broadcastChanges();
        } catch (Throwable ignored) {
            // ignore
        }
    }

    /**
     * Moves a locked player to the configured safe spawn (overworld spawn column, top motion-blocking
     * block). Updates the protection anchor to the safe point; the original position remains in the
     * pending_restore row for recovery. Returns false on any failure (caller kicks Fail-Closed).
     */
    private boolean teleportToSafeSpawn(AuthSession s, ServerPlayer player) {
        try {
            ServerLevel overworld = server.overworld();
            if (overworld == null) {
                return false;
            }
            BlockPos sp = overworld.getRespawnData().pos();
            int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING, sp.getX(), sp.getZ());
            if (y <= overworld.getMinY()) {
                y = sp.getY();
            }
            double x = sp.getX() + 0.5;
            double yy = y;
            double z = sp.getZ() + 0.5;
            boolean ok = player.teleportTo(overworld, x, yy, z, Set.of(), 0f, 0f, true);
            if (!ok) {
                return false;
            }
            player.setDeltaMovement(0.0, 0.0, 0.0);
            player.fallDistance = 0f;
            player.setOnGround(true);
            s.anchorDimension = "minecraft:overworld";
            s.anchorX = x;
            s.anchorY = yy;
            s.anchorZ = z;
            s.anchorYaw = 0f;
            s.anchorPitch = 0f;
            s.anchored = true;
            s.lastCorrectionAt = 0;
            return true;
        } catch (Throwable t) {
            LOG.error("[UniLogin] safe spawn teleport failed for {}: {}", s.username, t.getClass().getName());
            return false;
        }
    }

    /** Fail-Closed before any Challenge was issued: keeps the row, logs/audits, kicks with restoreFailed (37). */
    private void restoreFailBeforeChallenge(AuthSession s, ServerPlayer player, String category) {
        auditRestoreFailure(s, category);
        emitFailure(s, ResultCode.ERR_RESTORE_FAILED.code(), AuthMethod.PASSWORD, 0, 0);
        if (s.hello) {
            send(s, new Messages.Kick(ResultCode.ERR_RESTORE_FAILED.code(), 0));
        }
        if (player != null) {
            disconnect(player, "unilogin.kick.restoreFailed", Map.of());
        }
        closeSession(s, "restore-failed:" + category);
    }

    private void auditRestoreFailure(AuthSession s, String category) {
        String safeCategory = category == null ? "unknown" : category;
        LOG.error("[UniLogin] pending_restore failure for {} ({}): Fail-Closed; recovery data retained and player not admitted",
                s.username, safeCategory);
        try {
            audit.log("RESTORE_FAILURE", "ERROR", "SYSTEM", null, null, "restore", s.username,
                    s.incomingUuid == null ? null : s.incomingUuid.toString(), "FAILED", "ERR_RESTORE_FAILED",
                    Map.of("reasonCategory", safeCategory));
        } catch (Throwable ignored) {
            // audit failures must not change the Fail-Closed decision
        }
    }

    /**
     * Applies the authoritative pending_restore row before granting AUTHENTICATED: verifies
     * format/sha again, restores inventory (if the row has a backup), teleports back to the
     * original position, force-saves the player, then deletes the row (optimistic updated_at) and
     * finalizes authentication. Any failure is Fail-Closed: the row is retained and the player is
     * kicked with ERR_RESTORE_FAILED (37) and never admitted.
     */
    private void beginRestoreBeforeAuth(AuthSession s, ServerPlayer player, Outcome o, boolean fromCommand,
                                        long requestId, int action, boolean autoPath, long token) {
        if (!AuthAttempt.isPending(sessions.get(s.playerId), s, token)) {
            return;
        }
        Database.PendingRestore row = s.restoreRow;
        String err = null;
        ListTag invList = null;
        ServerLevel target = null;
        if (row == null) {
            err = "row_missing";
        } else {
            err = RestoreCodec.validate(row.backupFormat, row.inventoryBackup, row.backupSha256);
            if (err == null && row.inventoryBackup != null) {
                CompoundTag parsed = s.restoreInventory;
                if (parsed == null) {
                    err = "deserialize_failed";
                } else {
                    // getList(key, heldType): inventory list holds NbtCompound entries.
                    Tag invTag = parsed.get("inventory");
                    if (invTag instanceof ListTag list
                            && (list.isEmpty() || list.get(0) instanceof CompoundTag)) {
                        invList = list;
                    } else {
                        err = "deserialize_failed";
                    }
                }
            }
            if (err == null) {
                try {
                    Identifier id = Identifier.tryParse(row.dimension);
                    if (id == null) {
                        err = "dimension_invalid";
                    } else {
                        target = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
                        if (target == null) {
                            err = "dimension_missing";
                        }
                    }
                } catch (Throwable t) {
                    err = "dimension_invalid";
                }
            }
        }
        if (err == null) {
            try {
                // The player is about to be moved back to the original position; disable the
                // safe-spawn anchor enforcement for this AUTHENTICATING window (the tick guard
                // would otherwise pull the restored position back to the safe spawn).
                s.anchored = false;
                if (invList != null) {
                    if (player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
                        player.closeContainer();
                    }
                    ValueInput readView = TagValueInput.create(ProblemReporter.DISCARDING,
                            player.level().registryAccess(), s.restoreInventory);
                    player.getInventory().clearContent();
                    player.getInventory().load(readView.listOrEmpty("inventory", ItemStackWithSlot.CODEC));
                    // C-03: restore saved equipment slots (armor, offhand, body, saddle); backward-compatible
                    // with older rows that lack the "equipment" key.
                    readView.read("equipment", EntityEquipment.CODEC).ifPresent(eq -> {
                        for (EquipmentSlot slot : EquipmentSlot.values()) {
                            if (slot == EquipmentSlot.MAINHAND) {
                                continue;
                            }
                            ItemStack stack = eq.get(slot);
                            if (stack != null && !stack.isEmpty()) {
                                player.setItemSlot(slot, stack.copy());
                            }
                        }
                    });
                    player.inventoryMenu.setCarried(ItemStack.EMPTY);
                    ItemStack cursor = readView.read("cursor", ItemStack.CODEC).orElse(ItemStack.EMPTY);
                    if (cursor != null && !cursor.isEmpty()) {
                        player.inventoryMenu.setCarried(cursor);
                    }
                    player.getInventory().setChanged();
                    player.inventoryMenu.sendAllDataToRemote();
                    player.inventoryMenu.broadcastChanges();
                }
                boolean tp = player.teleportTo(target, row.posX, row.posY, row.posZ, Set.of(), row.yaw, row.pitch, true);
                if (!tp) {
                    err = "teleport_failed";
                }
            } catch (Throwable t) {
                err = "apply_failed";
            }
        }
        if (err == null) {
            try {
                savePlayerDataStrict(player);
            } catch (Throwable t) {
                err = "save_failed";
            }
        }
        if (!AuthAttempt.isPending(sessions.get(s.playerId), s, token)) {
            return;
        }
        if (err != null) {
            restoreFailAfterAuth(s, player, o, fromCommand, requestId, action, autoPath, err);
            return;
        }
        final Database.PendingRestore frow = row;
        try {
            authPool.execute(() -> {
                boolean ok;
                try {
                    ok = db.consumePendingRestore(s.playerKey(), frow.updatedAt);
                } catch (Database.StorageException e) {
                    ok = false;
                }
                final boolean fok = ok;
                server.execute(() -> afterRestoreConsumed(s, player, o, fromCommand, requestId, action, autoPath, token, fok));
            });
        } catch (RejectedExecutionException e) {
            restoreFailAfterAuth(s, player, o, fromCommand, requestId, action, autoPath, "delete_failed");
        }
    }

    private void afterRestoreConsumed(AuthSession s, ServerPlayer player, Outcome o, boolean fromCommand,
                                      long requestId, int action, boolean autoPath, long token, boolean ok) {
        if (!AuthAttempt.isPending(sessions.get(s.playerId), s, token)) {
            return;
        }
        if (!ok) {
            // Row could not be deleted (DB error or concurrent version change): keep Fail-Closed.
            restoreFailAfterAuth(s, player, o, fromCommand, requestId, action, autoPath, "delete_failed");
            return;
        }
        s.restoreArmed = false;
        s.restoreRow = null;
        s.restoreInventory = null;
        LOG.info("[UniLogin] pending_restore recovered and cleared for {}", s.username);
        finalizeAuthSuccess(s, player, o, fromCommand, requestId, action, autoPath);
    }

    /** Fail-Closed after an authentication attempt succeeded but recovery failed: kick 37, never admit, keep row. */
    private void restoreFailAfterAuth(AuthSession s, ServerPlayer player, Outcome o, boolean fromCommand,
                                      long requestId, int action, boolean autoPath, String category) {
        auditRestoreFailure(s, category);
        s.inFlight = false;
        s.autoInFlight = false;
        s.state = AuthState.AUTHENTICATING;
        AuthMethod method = o.failMethod != null ? o.failMethod
                : (o.apiMethod != null ? o.apiMethod : AuthMethod.PASSWORD);
        emitFailure(s, ResultCode.ERR_RESTORE_FAILED.code(), method, 0, 0);
        if (!autoPath) {
            if (fromCommand) {
                chat(player, "unilogin.error.restore_failed", Map.of());
            } else {
                send(s, new Messages.AuthResult(action, requestId, ResultCode.ERR_RESTORE_FAILED.code(), 0, 0, 0, 0));
            }
        }
        if (s.hello) {
            send(s, new Messages.Kick(ResultCode.ERR_RESTORE_FAILED.code(), 0));
        }
        if (player != null) {
            disconnect(player, "unilogin.kick.restoreFailed", Map.of());
        }
        if (o != null && o.onRestoreFailCallback != null) {
            try {
                o.onRestoreFailCallback.run();
            } catch (Throwable ignored) {
                // ignore callback error during Fail-Closed teardown
            }
        }
        closeSession(s, "restore-failed:" + category);
    }

    /** H-02: shared force-login completion routing through pending_restore, title clear, and metadata resync. */
    void completeForceLogin(AuthSession s, ServerPlayer player, Database.AccountRecord account, long token,
                            Runnable onSuccess, Runnable onRestoreFail) {
        if (s == null || player == null || account == null
                || !AuthAttempt.isPending(sessions.get(s.playerId), s, token)) {
            return;
        }
        s.account = account;
        Outcome o = new Outcome();
        o.action = 0;
        o.requestId = 0;
        o.code = 0;
        o.authMethod = ProtocolConstants.AUTH_METHOD_FORCE_LOGIN;
        o.authenticated = true;
        o.remainingAttempts = 0xFF;
        o.successEvent = true;
        o.apiMethod = AuthMethod.FORCE_LOGIN;
        o.authSource = AuthSource.valueOf(account.authSource);
        o.account = account;
        o.onSuccessCallback = onSuccess;
        o.onRestoreFailCallback = onRestoreFail;
        if (s.restoreArmed) {
            beginRestoreBeforeAuth(s, player, o, false, 0, 0, true, token);
        } else {
            finalizeAuthSuccess(s, player, o, false, 0, 0, true);
        }
    }

    /** Force-saves all online player data (vanilla {@code PlayerManager.saveAllPlayerData}; the single-player save method is protected). */
    private void savePlayerDataStrict(ServerPlayer player) throws Exception {
        // saveAllPlayerData() writes every online player's data, including this player, so the
        // restored position/inventory are durable before the pending_restore row is consumed.
        server.getPlayerList().saveAll();
    }

    /** Common AUTHENTICATED transition: events, OK result, protection unlock and logging. */
    private void finalizeAuthSuccess(AuthSession s, ServerPlayer player, Outcome o, boolean fromCommand,
                                     long requestId, int action, boolean autoPath) {
        long now = System.currentTimeMillis();
        if (o.account != null) {
            s.account = o.account;
        }
        s.inFlight = false;
        s.autoInFlight = false;
        s.state = AuthState.AUTHENTICATED;
        s.authSuccessFired = true;
        s.remainingAttempts = 0xFF;
        s.ledger.clear();
        s.currentNonce = null;
        s.rsa = null;
        clearTitle(s, player); // task-40: auth success clears the persistent reminder title/subtitle
        s.reminderActive = false;
        s.restoreArmed = false;
        s.restoreRow = null;
        s.restoreInventory = null;
        ApiRuntime.dispatch(new UniLoginAuthSuccessEvent(now, s.playerId, s.username,
                o.authSource == null ? AuthSource.OFFLINE : o.authSource,
                o.apiMethod == null ? AuthMethod.PASSWORD : o.apiMethod));
        if (fromCommand) {
            String key = o.commandMessageKey != null ? o.commandMessageKey
                    : (action == ProtocolConstants.ACTION_REGISTER ? "unilogin.chat.register.success" : "unilogin.chat.login.success");
            chat(player, key, Map.of());
            if (s.hello && s.clientCompatible) {
                send(s, new Messages.AuthResult(0, 0, 0, 0xFF, 0, 0, o.authMethod == 0 ? 1 : o.authMethod));
            }
        } else {
            if (!autoPath) {
                send(s, new Messages.AuthResult(action, requestId, 0, 0xFF, 0, 0, o.authMethod == 0 ? 1 : o.authMethod));
            } else if (s.hello && s.clientCompatible) {
                // Active-OK notification (e.g. /unilogin forcelogin while GUI is open) closes LoginScreen.
                send(s, new Messages.AuthResult(0, 0, 0, 0xFF, 0, 0, o.authMethod == 0 ? 1 : o.authMethod));
            }
            // task-36: one short green confirmation line after a successful GUI (AuthSubmit) or
            // auto authentication, so old "not registered"/guide chat lines are not the last word.
            if (o.apiMethod != AuthMethod.FORCE_LOGIN) {
                chat(player, ClientViewPolicy.authSuccessChatKey(o.registerEvent || action == ProtocolConstants.ACTION_REGISTER),
                        Map.of());
            }
        }
        ProtectionManager.onUnlock(s, player);
        // task-82: locked void episodes only show self in Tab and suppress team/scoreboard/bossbar;
        // after auth re-send the full player list + current scoreboard/team/bossbar state.
        // task-231 (task-222 RISK-B): metadata-only pre-clear BEFORE any auth resync (incl.
        // player-list/Tab + team/objective/display/bossbar current-state create/add): a client
        // may already hold join-time pre-existing metadata during the locked episode, so the
        // restore below must clear first or the second ADD throws "already exists"/Network
        // Protocol Error.
        clearClientMetadataBeforeAuthRestore(player);
        resyncPlayerListAfterAuth(player);
        resyncScoreboardAndBossBarsAfterAuth(player);
        if (o.onSuccessCallback != null) {
            try {
                o.onSuccessCallback.run();
            } catch (Throwable ignored) {
                // ignore callback error after auth succeeded
            }
        }
        if (autoPath) {
            LOG.info("[UniLogin] {} authenticated via {} (auto path)", s.username, o.apiMethod);
        } else {
            LOG.info("[UniLogin] {} authenticated (action={}, method={})", s.username, action, o.apiMethod);
        }
    }

    private void failClosedKick(AuthSession s, ServerPlayer player) {
        emitFailure(s, 28, AuthMethod.PASSWORD, 0, 0);
        disconnect(player, "unilogin.kick.storageUnavailable", Map.of());
        closeSession(s, "storage-failure");
    }

    // ------------------------------------------------------------------ sending

    private ServerPlayer playerOrNull(AuthSession s) {
        return playerOf(s);
    }

    void send(AuthSession s, Object message) {
        if (s == null || s.closed || server == null) {
            return;
        }
        ServerPlayer p = playerOf(s);
        if (p == null) {
            LOG.debug("[UniLogin][diag] send dropped: player not found user={} msg={}", s.username,
                    message == null ? "null" : message.getClass().getSimpleName());
            return;
        }
        try {
            byte[] wire = WireCodec.encodeWire(message);
            if (wire.length > ProtocolConstants.MAX_WIRE_ABS) {
                LOG.error("[UniLogin] refusing to send oversized outbound frame ({} bytes)", wire.length);
                return;
            }
            ForgeNetwork.sendToPlayer(p, wire);
            LOG.debug("[UniLogin][diag] send ok user={} msg={} wireLen={} online={} channel={}",
                    s.username, message.getClass().getSimpleName(), wire.length, p.isRemoved(), CHANNEL);
        } catch (Throwable t) {
            LOG.warn("[UniLogin] failed to send {}: {}: {}", message.getClass().getSimpleName(),
                    t.getClass().getName(), String.valueOf(t.getMessage()));
        }
    }

    private int remainingAuthSeconds(AuthSession s) {
        // task-40: single source of truth shared with the persistent title subtitle countdown.
        return ReminderStyle.remainingSeconds(s.authDeadline, System.currentTimeMillis());
    }

    private int uiDefaultModeValue() {
        // LOGIN_MODE §2.1: Challenge.defaultUiMode returns the forced value in GUI/CHAT mode, else ui.defaultUiMode.
        return LoginModePolicy.challengeDefaultUiMode(config.ui.loginMode, config.ui.defaultUiMode);
    }

    /** LOGIN_MODE §3: forced-CHAT channel rules apply to unauthenticated CHAT sessions that are not protocol-mismatched. */
    private boolean forcedChatChannels(AuthSession s) {
        return LoginModePolicy.forcedChatChannels(config.ui.loginMode, s.mode, s.incompatible)
                && s.state == AuthState.UNAUTHENTICATED;
    }

    /** LOGIN_MODE §3.2: custom chatText with {player}/{seconds}/{attempts}/{min}/{max} (unknown placeholders kept literal). */
    private String customChatText(AuthSession s, String template) {
        return LoginModePolicy.chatText(template, s.username, remainingAuthSeconds(s),
                ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts),
                config.security.password.minLength, config.security.password.maxLength);
    }

    /** LOGIN_MODE §3.2: send a custom chat line with the standard prefix (an existing [UniLogin] prefix is not duplicated). */
    private void sendCustomChat(AuthSession s, ServerPlayer p, String rendered) {
        if (p == null || rendered == null || rendered.isEmpty()) {
            return;
        }
        String loc = localeFor(p);
        p.sendSystemMessage(ChatFx.render(withChatPrefix(rendered), i18n, loc), false);
    }

    private void sendChallenge(AuthSession s) {
        LOG.debug("[UniLogin][diag] sendChallenge enter user={} closed={} state={} hello={} rsa={} player={} online={}",
                s.username, s.closed, s.state, s.hello, s.rsa != null, playerOf(s) != null,
                playerOf(s) != null && !playerOf(s).isRemoved());
        if (s.rsa == null || s.closed || stopping) {
            return;
        }
        long now = System.currentTimeMillis();
        byte[] nonce = new byte[ProtocolConstants.NONCE_LEN];
        random.nextBytes(nonce);
        long expiresAt = Math.min(now + config.protocol.challengeTtlMs, s.authDeadline);
        if (expiresAt <= now) {
            expiresAt = now + 1;
        }
        s.ledger.register(nonce, now, expiresAt);
        s.currentNonce = nonce;
        s.challengeIssuedAt = now;
        s.challengeExpiresAt = expiresAt;
        int ttlSec = Math.max(1, Math.min(3600, (int) Math.ceil((expiresAt - now) / 1000.0)));
        int authSec = remainingAuthSeconds(s);
        PasswordPolicy.Rules rules = config.security.rules();
        String locale = s.clientLocale;
        // LOGIN_MODE §3: serverAnnouncement / Challenge.welcome only follows the first chat guide
        // (chatOn); forced CHAT + showChat=false + compatible => empty welcome; AUTO/GUI/incompatible keep legacy.
        Messages.Challenge ch = new Messages.Challenge(nonce, ProtocolCrypto.encodeSpki(s.rsa.getPublic()),
                uiDefaultModeValue(), ttlSec, authSec, Math.max(0, Math.min(255, s.remainingAttempts)),
                rules.minLength(), rules.maxLength(), rules.whitelistRegex(),
                i18n.titleFor(locale),
                LoginModePolicy.isForcedChat(config.ui.loginMode) && !config.ui.chatLogin.showChat
                        && !s.incompatible ? "" : i18n.welcomeFor(locale, s.username));
        send(s, ch);
    }

    private void rotateChallenge(AuthSession s) {
        if (s.closed || s.rsa == null || s.state != AuthState.UNAUTHENTICATED || stopping) {
            return;
        }
        s.ledger.invalidateCurrent(System.currentTimeMillis());
        s.currentNonce = null;
        sendChallenge(s);
    }

    private void sendModeState(AuthSession s, int mode, boolean guiOpen, int reason) {
        send(s, new Messages.ModeState(mode, guiOpen, reason, remainingAuthSeconds(s)));
    }

    private void sendOpenGui(AuthSession s, int reason) {
        if (!s.hello || s.state != AuthState.UNAUTHENTICATED || s.closed) {
            return;
        }
        clearTitle(s, playerOf(s)); // task-40: opening the GUI clears any persistent title reminder
        s.mode = ProtocolConstants.UI_GUI;
        s.reminderActive = false;
        s.lastGuiOpenAt = System.currentTimeMillis();
        send(s, new Messages.OpenGui(s.currentForm, remainingAuthSeconds(s), reason));
    }

    private String guiButtonFor(AuthSession s) {
        if (s.hello && s.clientCompatible && s.state == AuthState.UNAUTHENTICATED
                && (s.mode == ProtocolConstants.UI_GUI || s.mode == ProtocolConstants.UI_CHAT)) {
            String b = i18n.raw(s.clientLocale, "unilogin.chat.button.gui");
            return b == null ? "" : b;
        }
        return "";
    }

    private void sendChatGuide(AuthSession s, boolean chatModeSwitch) {
        ServerPlayer p = playerOf(s);
        if (p == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (forcedChatChannels(s)) {
            // LOGIN_MODE §3.1 forced CHAT: titleOn=showTitle (independent of interval/display),
            // chatOn=showChat (first guide + interval>0 periodic reminder; serverAnnouncement follows the
            // first chat guide and is sent only while chatOn). No automatic GUI button in forced CHAT.
            boolean showChat = config.ui.chatLogin.showChat;
            s.mode = ProtocolConstants.UI_CHAT;
            if (showChat) {
                String ann = i18n.announcement();
                if (!ann.isEmpty() && s.lastGuidanceAt == 0) {
                    String rendered = ann.replace("{player}", s.username).replace("{prefix}", "");
                    p.sendSystemMessage(ChatFx.render(withChatPrefix(rendered), i18n, localeFor(p)), false);
                }
                s.lastGuidanceAt = now;
                String custom = config.ui.chatLogin.chatText;
                if (custom != null && !custom.isEmpty()) {
                    sendCustomChat(s, p, customChatText(s, custom));
                } else {
                    Map<String, Object> args = new LinkedHashMap<>();
                    args.put("guiButton", "");
                    args.put("seconds", remainingAuthSeconds(s));
                    args.put("min", config.security.password.minLength);
                    args.put("max", config.security.password.maxLength);
                    args.put("attempts", Math.max(0, s.remainingAttempts));
                    String key = ClientViewPolicy.chatGuideKey(chatModeSwitch,
                            s.currentForm == ProtocolConstants.FORM_REGISTER);
                    chat(p, key, args);
                }
            }
            int reminderInterval = config.protocol.chatReminderIntervalSeconds;
            boolean showTitle = config.ui.chatLogin.showTitle;
            s.reminderActive = LoginModePolicy.chatReminderActive(config.ui.loginMode, showTitle, showChat, reminderInterval);
            s.chatReminderAt = (showChat && reminderInterval > 0) ? now + reminderInterval * 1000L : Long.MAX_VALUE;
            if (showTitle) {
                sendPersistentTitleStart(s, p); // title persists regardless of interval / chatReminderDisplay
            } else {
                clearTitle(s, p);
            }
            return;
        }
        // ---- AUTO/GUI legacy behaviour (unchanged; also the protocol-mismatch fallback)
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("guiButton", guiButtonFor(s));
        args.put("seconds", remainingAuthSeconds(s));
        args.put("min", config.security.password.minLength);
        args.put("max", config.security.password.maxLength);
        args.put("attempts", Math.max(0, s.remainingAttempts));
        // task-34: on the REGISTER form (unregistered player) switching to chat must guide
        // /register, never /login. The chatMode login guide is only for the LOGIN form.
        String key = ClientViewPolicy.chatGuideKey(chatModeSwitch,
                s.currentForm == ProtocolConstants.FORM_REGISTER);
        // serverAnnouncement precedes the first chat guidance (plain coloured text, {player} substituted)
        String ann = i18n.announcement();
        if (!ann.isEmpty() && s.lastGuidanceAt == 0) {
            String rendered = ann.replace("{player}", s.username).replace("{prefix}", "");
            p.sendSystemMessage(ChatFx.render(withChatPrefix(rendered), i18n, localeFor(p)), false);
        }
        s.lastGuidanceAt = now;
        chat(p, key, args);
        s.mode = ProtocolConstants.UI_CHAT;
        int reminderInterval = config.protocol.chatReminderIntervalSeconds;
        s.reminderActive = ClientViewPolicy.reminderEnabled(reminderInterval);
        s.nextReminderAt = now + Math.max(1, reminderInterval) * 1000L;
        // task-40: default title display -> persistent title + per-second subtitle countdown
        // (only while reminders are enabled, i.e. interval > 0). display=chat / interval=0 -> no title.
        if (ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, reminderInterval)) {
            sendPersistentTitleStart(s, p);
        } else {
            clearTitle(s, p);
        }
    }

    /**
     * Sends the single short logout line for a /logout (task-36: CHAT mode gets &quot;Logged out.&quot;
     * plus the clickable [Window login] button; a vanilla/no-hello client gets &quot;Logged out.&quot;
     * plus the /login usage hint instead). GUI-mode compatible clients get no chat line at all
     * (the GUI reopens directly). Never used for normal chat guides/reminders.
     */
    private void sendLogoutLine(AuthSession s, ServerPlayer p, ClientViewPolicy.LogoutChat kind) {
        if (p == null || kind == ClientViewPolicy.LogoutChat.NONE) {
            return;
        }
        try {
            String loc = localeFor(p);
            String line = i18n.format(loc, "unilogin.chat.logout.success", Map.of());
            if (kind == ClientViewPolicy.LogoutChat.WINDOW_BUTTON) {
                String button = i18n.raw(loc, "unilogin.chat.button.gui");
                if (button != null && !button.isEmpty()) {
                    // Vanilla v2 sample: two spaces before the clickable [Window login].
                    line = line + "  " + button;
                }
            } else {
                String usage = i18n.raw(loc, "unilogin.cmd.usage.login");
                if (usage != null && !usage.isEmpty()) {
                    line = line + " &7" + usage;
                }
            }
            p.sendSystemMessage(ChatFx.render(withChatPrefix(line), i18n, loc), false);
        } catch (Throwable t) {
            LOG.debug("[UniLogin] logout chat line failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * Periodic reminder for a CHAT-mode, unauthenticated player (task-38, default every 10s).
     * {@code protocol.chatReminderDisplay} selects where it is shown: {@code title} (default) sends
     * a short title + subtitle + fade packet trio; {@code chat} sends the existing short one-line
     * chat reminder. GUI mode / authenticated players never receive periodic reminders. The first
     * guide is always a single chat message sent immediately by {@link #sendChatGuide}.
     */
    private Map<String, Object> reminderSecondsArgs(AuthSession s) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("seconds", remainingAuthSeconds(s));
        args.put("min", config.security.password.minLength);
        args.put("max", config.security.password.maxLength);
        return args;
    }

    /**
     * task-40 big title: ASCII brackets in accent colours + per-character teal→violet gradient,
     * bold; localized word (Register/Login). ASCII-only so no missing-glyph boxes on any client.
     */
    private Component reminderTitleComponent(AuthSession s, ServerPlayer p, boolean register) {
        if (forcedChatChannels(s)) {
            // LOGIN_MODE §3.2: titleText replaces only the main title (no automatic [ ] wrapping; {player} replaced).
            String custom = config.ui.chatLogin.titleText;
            if (custom != null && !custom.isEmpty()) {
                String rendered = LoginModePolicy.titleText(custom, s.username);
                if (rendered.indexOf('&') >= 0) {
                    return ChatFx.render(rendered, i18n, localeFor(p)); // text's own & colour codes decide the style
                }
                return Component.literal(rendered).setStyle(Style.EMPTY
                        .withColor(TextColor.fromRgb(io.github.codfish789.unilogin.core.client.VanillaUiLayout.HUD_TITLE_GOLD))
                        .withBold(true)); // no colour code -> existing gold title style
            }
        }
        String loc = localeFor(p);
        String key = register ? "unilogin.reminder.title.register" : "unilogin.reminder.title.login";
        String word = I18n.stripColors(i18n.format(loc, key, Map.of())).trim();
        if (word.isEmpty()) {
            word = register ? "Register" : "Login";
        }
        // vanilla style v2: the whole "[ Register ]" / "[ Login ]" title (brackets included) is a
        // single gold #FFAA00, bold, with the vanilla shadow. No gradient / aurora palette.
        String full = "[" + " " + word + " " + "]";
        return Component.literal(full).setStyle(Style.EMPTY
                .withColor(TextColor.fromRgb(io.github.codfish789.unilogin.core.client.VanillaUiLayout.HUD_TITLE_GOLD))
                .withBold(true));
    }

    /**
     * task-69 subtitle: command hint only (cyan bold command, gray args); the countdown and remaining
     * attempts live in the actionbar (overlay message) above the hotbar, not in the subtitle.
     */
    private Component reminderSubtitleComponent(AuthSession s, ServerPlayer p) {
        boolean register = s.currentForm == ProtocolConstants.FORM_REGISTER;
        String key = register ? "unilogin.reminder.subtitle.register" : "unilogin.reminder.subtitle.login";
        return text(p, key, Map.of());
    }

    /**
     * task-69 actionbar (the smallest title, above the hotbar): Time left + Attempts left, localized
     * labels gray and numbers gold bold. Attempts come from the real server-side remainingAttempts
     * (3-&gt;2-&gt;1 after wrong passwords); refreshed every second and immediately when either value changes.
     * Sent for every unauthenticated CHAT player including no-mod/vanilla (s.hello=false).
     */
    private Component reminderActionbarComponent(AuthSession s, ServerPlayer p, int seconds, int attempts) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("seconds", seconds);
        args.put("attempts", attempts);
        return text(p, "unilogin.reminder.actionbar", args);
    }

    /**
     * Start (or restart) the persistent title: fade(0, 1_000_000, 0) + styled Title + styled command
     * Subtitle + actionbar (Time left / Attempts left). Later updates resend ONLY the actionbar
     * message (and the static subtitle on form change), never resetting the title fade.
     */
    private void sendPersistentTitleStart(AuthSession s, ServerPlayer p) {
        if (p == null || s.closed) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean register = s.currentForm == ProtocolConstants.FORM_REGISTER;
        int sec = remainingAuthSeconds(s);
        int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
        try {
            p.connection.send(new ClientboundSetTitlesAnimationPacket(ReminderStyle.TITLE_FADE_IN_TICKS,
                    ReminderStyle.TITLE_STAY_TICKS, ReminderStyle.TITLE_FADE_OUT_TICKS));
            p.connection.send(new ClientboundSetTitleTextPacket(reminderTitleComponent(s, p, register)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(reminderSubtitleComponent(s, p)));
            p.connection.send(new ClientboundSetActionBarTextPacket(reminderActionbarComponent(s, p, sec, attempts)));
        } catch (Throwable t) {
            LOG.debug("[UniLogin] persistent title send failed: {}", t.getClass().getSimpleName());
        }
        s.titleShown = true;
        s.titleForm = s.currentForm;
        s.titleSeconds = sec;
        s.titleAttempts = attempts;
        s.nextReminderAt = now + ReminderStyle.ACTIONBAR_REFRESH_MS;
    }

    /**
     * task-69 per-second actionbar refresh: only ClientboundSetActionBarTextPacket (title/subtitle
     * remain visible; no fade/timer reset). Also called early when seconds or real attempts change.
     */
    private void sendTitleActionbarRefresh(AuthSession s, ServerPlayer p, int seconds, int attempts) {
        if (p == null || s.closed) {
            return;
        }
        try {
            p.connection.send(new ClientboundSetActionBarTextPacket(reminderActionbarComponent(s, p, seconds, attempts)));
        } catch (Throwable t) {
            LOG.debug("[UniLogin] actionbar refresh failed: {}", t.getClass().getSimpleName());
        }
        s.titleShown = true;
        s.titleForm = s.currentForm;
        s.titleSeconds = seconds;
        s.titleAttempts = attempts;
        s.nextReminderAt = System.currentTimeMillis() + ReminderStyle.ACTIONBAR_REFRESH_MS;
    }

    /**
     * Clear title+subtitle AND the actionbar on the client (auth success, GUI open, logout-to-GUI,
     * display=chat, interval=0, kick/timeout/disconnect): ClearTitles(true) + empty actionbar text.
     */
    private void clearTitle(AuthSession s, ServerPlayer p) {
        boolean wasShown = s.titleShown;
        s.titleShown = false;
        s.titleForm = -1;
        s.titleSeconds = -1;
        s.titleAttempts = -1;
        if (wasShown && p != null) {
            try {
                p.connection.send(new ClientboundClearTitlesPacket(true));
                p.connection.send(new ClientboundSetActionBarTextPacket(Component.empty()));
            } catch (Throwable t) {
                LOG.debug("[UniLogin] clear title/actionbar failed: {}", t.getClass().getSimpleName());
            }
        }
    }

    /** task-38/40 chat display mode unchanged: every interval one short one-line chat reminder, no title. */
    private void sendChatReminder(AuthSession s, ServerPlayer p) {
        if (p == null || s.closed || s.state != AuthState.UNAUTHENTICATED) {
            return;
        }
        long now = System.currentTimeMillis();
        int interval = config.protocol.chatReminderIntervalSeconds;
        if (s.mode != ProtocolConstants.UI_CHAT) {
            s.nextReminderAt = now + Math.max(1, interval) * 1000L;
            s.chatReminderAt = Long.MAX_VALUE;
            return;
        }
        if (forcedChatChannels(s)) {
            // LOGIN_MODE §3.1/§3.2 forced CHAT: showChat controls guide/reminder chat lines; chatReminderDisplay
            // is ignored; chatText (if non-empty) replaces the built-in reminder line.
            if (!config.ui.chatLogin.showChat) {
                s.chatReminderAt = Long.MAX_VALUE;
                return;
            }
            String custom = config.ui.chatLogin.chatText;
            if (custom != null && !custom.isEmpty()) {
                sendCustomChat(s, p, customChatText(s, custom));
            } else {
                boolean register = s.currentForm == ProtocolConstants.FORM_REGISTER;
                String key = register ? "unilogin.chat.guide.reminderRegister" : "unilogin.chat.guide.reminder";
                chat(p, key, reminderSecondsArgs(s));
            }
            s.chatReminderAt = interval > 0 ? now + interval * 1000L : Long.MAX_VALUE;
            s.reminderActive = LoginModePolicy.chatReminderActive(config.ui.loginMode,
                    config.ui.chatLogin.showTitle, true, interval);
            return;
        }
        boolean register = s.currentForm == ProtocolConstants.FORM_REGISTER;
        String key = register ? "unilogin.chat.guide.reminderRegister" : "unilogin.chat.guide.reminder";
        chat(p, key, reminderSecondsArgs(s));
        s.nextReminderAt = now + Math.max(1, interval) * 1000L;
        s.reminderActive = ClientViewPolicy.reminderEnabled(interval);
    }

    /**
     * task-40: apply a config reload immediately for online sessions: title→chat clears the
     * persistent title and starts the chat schedule; chat→title starts the persistent title;
     * interval=0 clears it; GUI/authenticated sessions never keep a title.
     */
    private void onReminderConfigChanged() {
        long now = System.currentTimeMillis();
        int interval = config.protocol.chatReminderIntervalSeconds;
        boolean titleMode = ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval);
        for (AuthSession s : sessions.values()) {
            if (s.closed) {
                continue;
            }
            ServerPlayer p = playerOf(s);
            boolean eligible = s.state == AuthState.UNAUTHENTICATED && s.mode == ProtocolConstants.UI_CHAT;
            if (!eligible) {
                clearTitle(s, p);
                s.reminderActive = false;
                s.chatReminderAt = Long.MAX_VALUE;
                continue;
            }
            if (forcedChatChannels(s)) {
                // LOGIN_MODE §3.1 reload: showTitle/showChat/titleText/chatText apply immediately to online CHAT
                // sessions; loginMode itself only affects new connections / the next reauth episode.
                boolean showTitle = config.ui.chatLogin.showTitle;
                boolean showChat = config.ui.chatLogin.showChat;
                s.reminderActive = LoginModePolicy.chatReminderActive(config.ui.loginMode, showTitle, showChat, interval);
                if (showTitle) {
                    sendPersistentTitleStart(s, p); // restart -> new titleText/form title takes effect now
                } else {
                    clearTitle(s, p);
                }
                s.chatReminderAt = (showChat && interval > 0) ? now + interval * 1000L : Long.MAX_VALUE;
                continue;
            }
            // AUTO/GUI legacy behaviour (unchanged); also used when reload switches loginMode CHAT -> AUTO/GUI.
            s.chatReminderAt = Long.MAX_VALUE;
            if (interval <= 0) {
                clearTitle(s, p);
                s.reminderActive = false;
            } else if (titleMode) {
                s.reminderActive = true;
                sendPersistentTitleStart(s, p);
            } else {
                clearTitle(s, p);
                s.reminderActive = true;
                s.nextReminderAt = now + interval * 1000L;
            }
        }
    }

    // ------------------------------------------------------------------ inbound frames (main thread)

    public void handleInbound(UUID playerId, byte[] data, boolean oversized) {
        AuthSession s = sessions.get(playerId);
        if (s == null || s.closed) {
            return;
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            return;
        }
        if (s.incompatible) {
            return; // protocol-incompatible peer: chat-only mode
        }
        int limit = Math.min(ProtocolConstants.MAX_WIRE_ABS, config.protocol.maxInboundMessageBytes);
        if (oversized || data.length > limit) {
            violation(s, null);
            return;
        }
        WireCodec.Decoded decoded;
        try {
            decoded = WireCodec.decodeWire(data, limit);
        } catch (WireCodec.WireException e) {
            switch (e.kind()) {
                case UNREGISTERED:
                    return; // silently drop, never a violation
                case VERSION_MISMATCH:
                    onProtocolMismatch(s, player);
                    return;
                case TOO_LARGE:
                case VIOLATION:
                default: {
                    Long rid = WireCodec.tryExtractRequestId(data);
                    if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
                        return;
                    }
                    if (rid != null) {
                        send(s, new Messages.AuthResult(0, rid, ResultCode.ERR_BAD_REQUEST.code(),
                                Math.max(0, s.remainingAttempts), 0, 0, 0));
                    } else {
                        send(s, new Messages.Error(ResultCode.ERR_BAD_REQUEST.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
                    }
                    violation(s, null);
                    return;
                }
            }
        }
        if (decoded.message() instanceof Messages.ClientHello hello) {
            handleClientHello(s, player, hello);
        } else if (decoded.message() instanceof Messages.ModeSwitch ms) {
            handleModeSwitch(s, player, ms);
        } else if (decoded.message() instanceof Messages.AuthSubmit submit) {
            handleAuthSubmit(s, player, submit);
        } else {
            // S2C message type received from a client: direction violation.
            violation(s, null);
        }
    }

    private void onProtocolMismatch(AuthSession s, ServerPlayer player) {
        if (s.incompatible) {
            return;
        }
        s.incompatible = true;
        s.hello = false;
        s.clientCompatible = false;
        s.mode = ProtocolConstants.UI_CHAT;
        send(s, new Messages.Error(ResultCode.ERR_PROTOCOL_VERSION.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
        sendChatGuide(s, false);
    }

    private void violation(AuthSession s, String ignored) {
        if (s.closed || s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            return;
        }
        s.violations++;
        if (s.violations >= ProtocolConstants.MAX_VIOLATIONS) {
            ServerPlayer p = playerOf(s);
            if (p != null) {
                if (s.hello) {
                    send(s, new Messages.Kick(ResultCode.ERR_PROTOCOL_VIOLATION.code(), 0));
                }
                disconnect(p, "unilogin.error.protocol_violation", Map.of());
            }
            closeSession(s, "protocol-violation");
        }
    }

    private void handleClientHello(AuthSession s, ServerPlayer player, Messages.ClientHello hello) {
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            return;
        }
        if (s.hello) {
            // LOGIN_MODE §2.1 duplicate ClientHello: forced modes still return the forced mode + SERVER_DEFAULT.
            int dupMode = LoginModePolicy.duplicateHelloMode(config.ui.loginMode, s.mode, config.ui.defaultUiMode);
            sendModeState(s, dupMode, dupMode == ProtocolConstants.UI_GUI,
                    LoginModePolicy.duplicateHelloReason(config.ui.loginMode));
            return;
        }
        s.hello = true;
        s.clientCompatible = true;
        s.graceDegraded = false;
        String loc = I18n.normalizeLocale(hello.locale());
        if (!loc.isEmpty()) {
            s.clientLocale = loc;
        }
        int pref = hello.preferredUiMode();
        // LOGIN_MODE §2.1: AUTO honours pref/defaultUiMode; GUI/CHAT are server-forced (pref ignored, SERVER_DEFAULT).
        int effective = LoginModePolicy.effectiveMode(config.ui.loginMode, config.ui.defaultUiMode, pref);
        int reason = LoginModePolicy.modeReason(config.ui.loginMode, pref);
        s.mode = effective;
        if (effective == ProtocolConstants.UI_GUI) {
            clearTitle(s, player); // task-40: GUI mode never shows a persistent reminder title
            s.reminderActive = false;
            sendModeState(s, ProtocolConstants.UI_GUI, true, reason);
            send(s, new Messages.OpenGui(s.currentForm, remainingAuthSeconds(s), ProtocolConstants.OPEN_REASON_INITIAL));
            s.lastGuiOpenAt = System.currentTimeMillis();
        } else {
            sendModeState(s, ProtocolConstants.UI_CHAT, false, reason);
            sendChatGuide(s, false);
        }
        LOG.debug("[UniLogin] {} ClientHello: locale={} pref={} -> mode={}", s.username, loc, pref, effective);
    }

    private void handleModeSwitch(AuthSession s, ServerPlayer player, Messages.ModeSwitch ms) {
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            send(s, new Messages.Error(ResultCode.ERR_ALREADY_AUTHENTICATED.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
            return;
        }
        if (!s.hello) {
            send(s, new Messages.Error(ResultCode.ERR_INVALID_STATE.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
            return;
        }
        if (s.state != AuthState.UNAUTHENTICATED) {
            send(s, new Messages.Error(ResultCode.ERR_INVALID_STATE.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
            return;
        }
        int now = 0;
        LoginModePolicy.SwitchAction action = LoginModePolicy.modeSwitch(config.ui.loginMode, ms.requestedMode());
        if (action == LoginModePolicy.SwitchAction.FORCE_GUI_REOPEN) {
            // LOGIN_MODE §2.2 forced GUI: reject ModeSwitch(CHAT) -> stay GUI, no CHAT ModeState/guide,
            // clear title/reminders, reopen GUI directly (no cooldown wait) with SERVER_DEFAULT + CLIENT_REQUEST.
            clearTitle(s, player);
            s.mode = ProtocolConstants.UI_GUI;
            s.reminderActive = false;
            sendModeState(s, ProtocolConstants.UI_GUI, true, ProtocolConstants.MODE_REASON_SERVER_DEFAULT);
            send(s, new Messages.OpenGui(s.currentForm, remainingAuthSeconds(s), ProtocolConstants.OPEN_REASON_CLIENT_REQUEST));
            s.lastGuiOpenAt = System.currentTimeMillis();
            return;
        }
        if (action == LoginModePolicy.SwitchAction.FORCE_CHAT_REJECT) {
            // LOGIN_MODE §2.2 forced CHAT: reject ModeSwitch(GUI) -> stay CHAT, ModeState(CHAT,false,SERVER_DEFAULT),
            // never send OpenGui; re-arm title/chat channels (a guide only when showChat=true; no error/logout line).
            s.mode = ProtocolConstants.UI_CHAT;
            sendModeState(s, ProtocolConstants.UI_CHAT, false, ProtocolConstants.MODE_REASON_SERVER_DEFAULT);
            sendChatGuide(s, false);
            return;
        }
        if (ms.requestedMode() == ProtocolConstants.UI_CHAT) {
            s.mode = ProtocolConstants.UI_CHAT;
            sendModeState(s, ProtocolConstants.UI_CHAT, false, ProtocolConstants.MODE_REASON_CLIENT_MODE_SWITCH);
            sendChatGuide(s, true);
        } else {
            long nowMs = System.currentTimeMillis();
            boolean cooling = config.protocol.guiReopenCooldownMs > 0 && s.lastGuiOpenAt > 0
                    && nowMs < s.lastGuiOpenAt + config.protocol.guiReopenCooldownMs;
            if (cooling) {
                clearTitle(s, player); // task-40: leaving CHAT for GUI clears the persistent title
                s.mode = ProtocolConstants.UI_GUI;
                sendModeState(s, ProtocolConstants.UI_GUI, false, ProtocolConstants.MODE_REASON_CLIENT_MODE_SWITCH);
                chat(player, "unilogin.gui.notice.waiting", Map.of());
                return;
            }
            clearTitle(s, player); // task-40: leaving CHAT for GUI clears the persistent title
            s.mode = ProtocolConstants.UI_GUI;
            s.reminderActive = false;
            sendModeState(s, ProtocolConstants.UI_GUI, true, ProtocolConstants.MODE_REASON_CLIENT_MODE_SWITCH);
            send(s, new Messages.OpenGui(s.currentForm, remainingAuthSeconds(s), ProtocolConstants.OPEN_REASON_CLIENT_REQUEST));
            s.lastGuiOpenAt = nowMs;
        }
    }

    // ------------------------------------------------------------------ AuthSubmit (main thread phase A)

    private void handleAuthSubmit(AuthSession s, ServerPlayer player, Messages.AuthSubmit submit) {
        long now = System.currentTimeMillis();
        long rid = submit.requestId();
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            send(s, new Messages.AuthResult(0, rid, ResultCode.ERR_ALREADY_AUTHENTICATED.code(), 0xFF, 0, 0, 0));
            return;
        }
        if (s.state == AuthState.AUTHENTICATING || s.inFlight) {
            send(s, new Messages.AuthResult(0, rid, ResultCode.ERR_REQUEST_IN_FLIGHT.code(), s.remainingAttempts, 250, 0, 0));
            return;
        }
        if (!s.hello) {
            send(s, new Messages.Error(ResultCode.ERR_INVALID_STATE.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
            return;
        }
        if (s.rsa == null || s.currentNonce == null) {
            send(s, new Messages.Error(ResultCode.ERR_INVALID_STATE.code(), ProtocolConstants.PROTOCOL_VERSION, 0));
            return;
        }
        long minInterval = config.protocol.minSubmitIntervalMs;
        if (minInterval > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + minInterval) {
            int retry = (int) Math.max(1, Math.min(5000, s.lastAcceptedAt + minInterval - now));
            send(s, new Messages.AuthResult(0, rid, ResultCode.ERR_RATE_LIMITED.code(), s.remainingAttempts, retry, 0, 0));
            emitFailure(s, 11, AuthMethod.PASSWORD, 0, 0);
            return;
        }
        // Acquire the single in-flight slot.
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        long token = ++s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingRequestId = rid;
        s.pendingAction = 0;
        s.pendingFromCommand = false;
        KeyPair kp = s.rsa;
        byte[] nonce = s.currentNonce;
        try {
            authPool.execute(() -> {
                Stage1Result r1;
                try {
                    r1 = stage1Open(s, kp, submit, nonce, now);
                } catch (Throwable t) {
                    LOG.error("[UniLogin] stage1 error for {}: {}: {}", s.username, t.getClass().getName(), String.valueOf(t.getMessage()));
                    r1 = Stage1Result.error(28, 0);
                }
                Stage1Result finalR1 = r1;
                server.execute(() -> afterStage1(s, token, finalR1));
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            s.attemptToken++;
            send(s, new Messages.AuthResult(0, rid, ResultCode.ERR_SERVER_BUSY.code(), s.remainingAttempts, 1000, 0, 0));
            emitFailure(s, 13, AuthMethod.PASSWORD, 0, 0);
        }
    }

    // ------------------------------------------------------------------ stage 1 (auth thread): decrypt, nonce, resolve

    static final class Stage1Result {
        int errorCode; // != 0 -> direct failure (protocol-level or pre-auth checks), no PreAuth
        int errorAction = 0;
        long requestId;
        int action;
        String username;
        String password;
        Resolution res;
        boolean preAuthNeeded;
        AuthSource preAuthSource;
        AuthMethod preAuthMethod;
        boolean registrationAttempt;
        boolean rotate;
        boolean terminal;
        int kickReason;
        String kickKey;
        boolean replayNoRotate;
        boolean expiredKick26;
        int retryAfterMs;
        long banRemainingMs;
        int nextForm;
        boolean isIpSessionAttempt;

        static Stage1Result error(int code, int action) {
            Stage1Result r = new Stage1Result();
            r.errorCode = code;
            r.errorAction = action;
            return r;
        }
    }

    private Stage1Result stage1Open(AuthSession s, KeyPair kp, Messages.AuthSubmit submit, byte[] currentNonce, long acceptedAt) {
        Stage1Result r = new Stage1Result();
        r.requestId = submit.requestId();
        r.action = 0;
        ProtocolCrypto.AuthPlaintext pt;
        try {
            pt = ProtocolCrypto.openEnvelope(kp.getPrivate(), submit);
        } catch (ProtocolCrypto.EnvelopeException e) {
            r.errorCode = e.code();
            r.rotate = true;
            return r;
        }
        r.action = pt.action();
        r.requestId = submit.requestId();
        // Nonce classification (atomic under the session monitor).
        long now = System.currentTimeMillis();
        NonceLedger.State ns;
        synchronized (s) {
            ns = s.ledger.checkAndConsume(pt.nonce(), now, s.authDeadline);
        }
        if (ns != NonceLedger.State.OK) {
            r.action = 0; // nonce failures never echo a trustworthy action
            switch (ns) {
                case INVALID:
                    r.errorCode = ResultCode.ERR_NONCE_INVALID.code();
                    r.rotate = true;
                    break;
                case REPLAYED:
                    r.errorCode = ResultCode.ERR_NONCE_REPLAYED.code();
                    r.rotate = false;
                    r.replayNoRotate = true;
                    break;
                case EXPIRED:
                default:
                    r.errorCode = ResultCode.ERR_NONCE_EXPIRED.code();
                    if (now >= s.authDeadline) {
                        r.expiredKick26 = true;
                        r.terminal = true;
                        r.kickReason = ResultCode.ERR_IDLE_TIMEOUT.code();
                    } else {
                        r.rotate = true;
                    }
                    break;
            }
            return r;
        }
        // Action support.
        if (pt.action() != ProtocolConstants.ACTION_LOGIN && pt.action() != ProtocolConstants.ACTION_REGISTER) {
            r.errorCode = ResultCode.ERR_UNSUPPORTED_ACTION.code();
            // Hardening (RT-06): do not echo the invalid action (3/99/255) in AuthResult - the wire
            // codec requires action 0..2; reset to 0 like the other stage1 error paths.
            r.action = 0;
            r.rotate = true;
            return r;
        }
        // Username must match the connection identity (ASCII case-insensitive).
        if (!asciiEqualsIgnoreCase(pt.username(), s.username)) {
            r.errorCode = ResultCode.ERR_USERNAME_MISMATCH.code();
            r.rotate = true;
            return r;
        }
        r.username = pt.username();
        r.password = pt.password();
        // Fresh account read + resolution (expensive work on the auth pool).
        Database.AccountRecord byUuid;
        Database.AccountRecord byName;
        try {
            byUuid = s.offlineArrival ? null : db.findAccountByUuid(s.incomingUuid.toString());
            byName = db.findAccountByUsernameLower(s.usernameLower);
        } catch (Database.StorageException e) {
            r.errorCode = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            r.rotate = true;
            r.retryAfterMs = 1000;
            return r;
        }
        Resolution res = resolve(s, byUuid, byName, now);
        r.res = res;
        // Determine PreAuth descriptor + early policy gates.
        boolean allowReg = config.registration.allowRegistration;
        if (pt.action() == ProtocolConstants.ACTION_LOGIN) {
            switch (res.kind) {
                case R_OFFLINE_LOGIN:
                case R_PASSWORD:
                case R_MIGRATE:
                    r.preAuthNeeded = true;
                    r.preAuthSource = "MIGRATE".equals(resKindName(res.kind)) && res.upgradePremium
                            ? AuthSource.PREMIUM_VERIFIED
                            : ("MIGRATE".equals(resKindName(res.kind)) ? AuthSource.UNKNOWN : AuthSource.valueOf(res.account.authSource));
                    r.preAuthMethod = AuthMethod.PASSWORD;
                    r.registrationAttempt = false;
                    return r;
                case R_AUTO:
                    if (res.account != null && res.account.passwordHash != null) {
                        r.preAuthNeeded = true;
                        r.preAuthSource = AuthSource.valueOf(res.account.authSource);
                        r.preAuthMethod = AuthMethod.PASSWORD;
                        r.registrationAttempt = false;
                        return r;
                    }
                    // fall through when no password exists
                case R_OFFLINE_NEW:
                case R_UNKNOWN_NEW:
                case R_AUTO_PROVISION:
                case R_FIRST_PASSWORD:
                default:
                    // Login attempt against an account that does not exist / has no password.
                    recordNotRegisteredIpFailureOffThread(s, r, now);
                    return r;
                case R_KICK:
                    r.errorCode = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    r.terminal = true;
                    r.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    r.kickKey = res.kickKey == null ? "unilogin.kick.identityConflict" : res.kickKey;
                    return r;
            }
        } else {
            // REGISTER
            switch (res.kind) {
                case R_OFFLINE_NEW:
                case R_UNKNOWN_NEW:
                    if (!allowReg) {
                        r.errorCode = ResultCode.ERR_REGISTER_DISABLED.code();
                        r.rotate = true;
                        return r;
                    }
                    r.preAuthNeeded = true;
                    r.preAuthSource = res.kind == R_OFFLINE_NEW ? AuthSource.OFFLINE : AuthSource.UNKNOWN;
                    r.preAuthMethod = AuthMethod.PASSWORD;
                    r.registrationAttempt = true;
                    return r;
                case R_FIRST_PASSWORD:
                    if (!allowReg) {
                        r.errorCode = ResultCode.ERR_REGISTER_DISABLED.code();
                        r.rotate = true;
                        return r;
                    }
                    r.preAuthNeeded = true;
                    r.preAuthSource = AuthSource.PREMIUM_VERIFIED;
                    r.preAuthMethod = AuthMethod.PASSWORD;
                    r.registrationAttempt = true;
                    return r;
                default:
                    r.errorCode = ResultCode.ERR_ALREADY_REGISTERED.code();
                    r.rotate = true;
                    return r;
            }
        }
    }

    private static String resKindName(int kind) {
        switch (kind) {
            case R_OFFLINE_LOGIN: return "OFFLINE_LOGIN";
            case R_OFFLINE_NEW: return "OFFLINE_NEW";
            case R_PASSWORD: return "PASSWORD";
            case R_AUTO: return "AUTO";
            case R_FIRST_PASSWORD: return "FIRST_PASSWORD";
            case R_MIGRATE: return "MIGRATE";
            case R_UNKNOWN_NEW: return "UNKNOWN_NEW";
            case R_AUTO_PROVISION: return "AUTO_PROVISION";
            default: return "KICK";
        }
    }

    private static boolean asciiEqualsIgnoreCase(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        for (int i = 0; i < a.length(); i++) {
            char x = a.charAt(i);
            char y = b.charAt(i);
            if (x == y) {
                continue;
            }
            if (x >= 'A' && x <= 'Z') {
                x = (char) (x + 32);
            }
            if (y >= 'A' && y <= 'Z') {
                y = (char) (y + 32);
            }
            if (x != y) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ after stage 1 (main thread): PreAuth + stage 2

    private void afterStage1(AuthSession s, long token, Stage1Result r1) {
        if (sessions.get(s.playerId) != s || s.closed || s.attemptToken != token || s.state != AuthState.AUTHENTICATING) {
            return; // stale result: drop silently
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            closeSession(s, "gone");
            return;
        }
        if (r1.errorCode != 0) {
            handleStage1Error(s, player, token, r1);
            return;
        }
        // PreAuth dispatch on the main thread.
        UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(System.currentTimeMillis(), s.playerId, s.username,
                r1.preAuthSource, r1.preAuthMethod, r1.registrationAttempt);
        ApiRuntime.dispatch(pre);
        if (pre.isCancelled()) {
            Outcome o = new Outcome();
            o.action = r1.action;
            o.requestId = r1.requestId;
            o.code = ResultCode.ERR_PREAUTH_DENIED.code();
            o.authMethod = 0;
            o.terminal = true;
            o.kickReason = ResultCode.ERR_PREAUTH_DENIED.code();
            o.kickKey = "unilogin.kick.preauthDenied";
            o.failureEvent = true;
            o.failMethod = r1.preAuthMethod;
            o.remainingAttempts = s.remainingAttempts;
            o.rotate = false;
            s.pendingAction = r1.action;
            applyOutcome(s, token, o);
            return;
        }
        s.pendingAction = r1.action;
        final Stage1Result f = r1;
        try {
            authPool.execute(() -> {
                Outcome out;
                try {
                    out = stage2(s, f);
                } catch (Throwable t) {
                    LOG.error("[UniLogin] stage2 error for {}: {}: {}", s.username, t.getClass().getName(), String.valueOf(t.getMessage()));
                    out = new Outcome();
                    out.action = f.action;
                    out.requestId = f.requestId;
                    out.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                    out.rotate = true;
                    out.retryAfterMs = 1000;
                }
                Outcome finalOut = out;
                server.execute(() -> applyOutcome(s, token, finalOut));
            });
        } catch (RejectedExecutionException e) {
            Outcome o = new Outcome();
            o.action = f.action;
            o.requestId = f.requestId;
            o.code = ResultCode.ERR_SERVER_BUSY.code();
            o.rotate = true;
            o.retryAfterMs = 1000;
            o.remainingAttempts = s.remainingAttempts;
            applyOutcome(s, token, o);
        }
    }

    /** M-02: run ERR_NOT_REGISTERED IP failure recording on authPool, never on the server main thread. */
    private void recordNotRegisteredIpFailureOffThread(AuthSession s, Stage1Result r, long now) {
        r.errorCode = ResultCode.ERR_NOT_REGISTERED.code();
        r.rotate = true;
        r.nextForm = ProtocolConstants.FORM_REGISTER;
        r.retryAfterMs = 0;
        if (!s.ipBanAllowed) {
            return;
        }
        try {
            Database.FailureParams fp = new Database.FailureParams();
            fp.accountId = null;
            fp.ip = s.ip;
            fp.accountEnabled = false;
            fp.ipEnabled = true;
            fp.accountThreshold = config.bans.account.threshold;
            fp.accountWindowMs = config.bans.account.windowSeconds * 1000L;
            fp.accountBanMs = config.bans.account.banSeconds * 1000L;
            fp.ipThreshold = config.bans.ip.threshold;
            fp.ipWindowMs = config.bans.ip.windowSeconds * 1000L;
            fp.ipBanMs = config.bans.ip.banSeconds * 1000L;
            fp.now = now;
            Database.FailureOutcome fo = db.recordFailure(fp);
            if (fo.ipBanUntil > now) {
                r.errorCode = ResultCode.ERR_IP_TEMP_BANNED.code();
                r.banRemainingMs = fo.ipBanUntil - now;
                r.terminal = true;
                r.kickReason = ResultCode.ERR_IP_TEMP_BANNED.code();
                r.kickKey = "unilogin.kick.ipTempBanned";
                r.rotate = false;
            }
        } catch (Database.StorageException e) {
            r.errorCode = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            r.rotate = true;
            r.retryAfterMs = 1000;
        }
    }

    private void handleStage1Error(AuthSession s, ServerPlayer player, long token, Stage1Result r1) {
        Outcome o = new Outcome();
        o.action = r1.action;
        o.requestId = r1.requestId;
        o.code = r1.errorCode;
        o.remainingAttempts = r1.terminal && r1.banRemainingMs > 0 ? 0 : s.remainingAttempts;
        o.rotate = r1.rotate;
        o.terminal = r1.terminal;
        o.kickReason = r1.kickReason;
        o.kickKey = r1.kickKey;
        o.retryAfterMs = Math.max(0, r1.retryAfterMs);
        o.banRemainingMs = r1.banRemainingMs;
        o.nextForm = r1.nextForm;
        if (r1.expiredKick26) {
            o.terminal = true;
            o.kickReason = ResultCode.ERR_IDLE_TIMEOUT.code();
            o.kickKey = "unilogin.kick.timeout";
            o.rotate = false;
            o.remainingAttempts = 0;
        }
        o.failureEvent = o.code != 0 && isAuthFailureForEvent(o.code);
        o.failMethod = AuthMethod.PASSWORD;
        applyOutcome(s, token, o);
    }

    private static boolean isAuthFailureForEvent(int code) {
        switch (code) {
            case 14:
            case 15:
            case 16:
            case 17:
            case 18:
            case 19:
            case 30:
            case 31:
            case 34:
            case 35:
                return false;
            default:
                return true;
        }
    }

    // ------------------------------------------------------------------ stage 2 (auth thread): verify + DB

    private Outcome stage2(AuthSession s, Stage1Result r1) {
        long now = System.currentTimeMillis();
        Resolution res = r1.res;
        Outcome o = new Outcome();
        o.action = r1.action;
        o.requestId = r1.requestId;
        o.remainingAttempts = s.remainingAttempts;
        o.failMethod = r1.preAuthMethod;
        boolean login = r1.action == ProtocolConstants.ACTION_LOGIN;
        if (login) {
            return stage2Login(s, r1, res, now, o);
        }
        return stage2Register(s, r1, res, now, o);
    }

    private Outcome stage2Login(AuthSession s, Stage1Result r1, Resolution res, long now, Outcome o) {
        String password = r1.password;
        Database.AccountRecord a = res.account;
        // Policy: LOGIN never applies the new-password policy (only hash verification).
        if (res.kind == R_OFFLINE_LOGIN || res.kind == R_PASSWORD || res.kind == R_MIGRATE) {
            if (a == null || a.passwordHash == null) {
                o.code = ResultCode.ERR_NOT_REGISTERED.code();
                o.rotate = true;
                return o;
            }
            PasswordHasher.VerifyResult vr = PasswordHasher.verify(password, a.passwordHash);
            if (vr.outcome() == PasswordHasher.Outcome.CORRUPT) {
                LOG.error("[UniLogin] stored password hash for account id={} is corrupt; refusing login (Fail-Closed)", a.id);
                o.code = ResultCode.ERR_INTERNAL.code();
                o.rotate = true;
                o.failureEvent = true;
                return o;
            }
            if (vr.outcome() == PasswordHasher.Outcome.MISMATCH) {
                return registerPasswordFailure(s, a, now, o);
            }
            // Success: build transaction params.
            Database.LoginParams lp = new Database.LoginParams();
            lp.accountId = a.id;
            lp.expectedPasswordHash = a.passwordHash;
            lp.expectedSource = a.authSource;
            lp.now = now;
            lp.ip = s.ip;
            boolean grantSession = s.ipSessionAllowed && "OFFLINE".equals(a.authSource);
            lp.grantIpSession = grantSession;
            lp.sessionExpireTime = grantSession ? now + config.session.ipSession.ttlSeconds * 1000L : 0L;
            if (config.security.hash.autoUpgrade && vr.storedCost() < config.security.hash.bcryptCost) {
                lp.newPasswordHash = PasswordHasher.hash(password, config.security.hash.bcryptCost, random);
            }
            if (res.rename) {
                lp.renameLower = res.renameLower;
                lp.renameCanonical = res.renameCanonical;
                lp.renameOfflineUuid = res.renameOffline;
            }
            if (res.bindUuid != null) {
                lp.bindUuid = res.bindUuid;
            }
            if (res.upgradePremium) {
                lp.upgradeSourceTo = "PREMIUM_VERIFIED";
            }
            return completeLoginOutcome(s, a, lp, o, r1);
        }
        // R_AUTO with password present path (rare race): verify if possible, otherwise conflict.
        if (res.kind == R_AUTO && a != null && a.passwordHash != null) {
            PasswordHasher.VerifyResult vr = PasswordHasher.verify(password, a.passwordHash);
            if (vr.outcome() == PasswordHasher.Outcome.CORRUPT) {
                o.code = ResultCode.ERR_INTERNAL.code();
                o.rotate = true;
                return o;
            }
            if (vr.outcome() == PasswordHasher.Outcome.MISMATCH) {
                return registerPasswordFailure(s, a, now, o);
            }
            Database.LoginParams lp = new Database.LoginParams();
            lp.accountId = a.id;
            lp.expectedPasswordHash = a.passwordHash;
            lp.expectedSource = a.authSource;
            lp.now = now;
            lp.ip = s.ip;
            lp.grantIpSession = s.ipSessionAllowed && "OFFLINE".equals(a.authSource);
            lp.sessionExpireTime = lp.grantIpSession ? now + config.session.ipSession.ttlSeconds * 1000L : 0L;
            if (res.rename) {
                lp.renameLower = res.renameLower;
                lp.renameCanonical = res.renameCanonical;
                lp.renameOfflineUuid = res.renameOffline;
            }
            if (res.upgradePremium) {
                lp.upgradeSourceTo = "PREMIUM_VERIFIED";
            }
            return completeLoginOutcome(s, a, lp, o, r1);
        }
        // Unreachable fallbacks are Fail-Closed.
        o.code = ResultCode.ERR_IDENTITY_CONFLICT.code();
        o.terminal = true;
        o.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
        o.kickKey = "unilogin.kick.identityConflict";
        o.failureEvent = true;
        return o;
    }

    private Outcome registerPasswordFailure(AuthSession s, Database.AccountRecord a, long now, Outcome o) {
        Database.FailureParams fp = new Database.FailureParams();
        fp.accountId = a.id;
        fp.ip = s.ip;
        fp.accountEnabled = config.bans.account.enabled;
        fp.ipEnabled = s.ipBanAllowed;
        fp.accountThreshold = config.bans.account.threshold;
        fp.accountWindowMs = config.bans.account.windowSeconds * 1000L;
        fp.accountBanMs = config.bans.account.banSeconds * 1000L;
        fp.ipThreshold = config.bans.ip.threshold;
        fp.ipWindowMs = config.bans.ip.windowSeconds * 1000L;
        fp.ipBanMs = config.bans.ip.banSeconds * 1000L;
        fp.now = now;
        Database.FailureOutcome fo;
        try {
            fo = db.recordFailure(fp);
        } catch (Database.StorageException e) {
            o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            o.rotate = true;
            o.retryAfterMs = 1000;
            o.failureEvent = true;
            return o;
        }
        int newRemaining = Math.max(0, s.remainingAttempts - 1);
        o.hasNewRemaining = true;
        o.newRemainingAttempts = newRemaining;
        o.failureEvent = true;
        o.failMethod = AuthMethod.PASSWORD;
        o.failedAttemptsForEvent = fo.failedAttempts;
        if (fo.accountBanUntil > now) {
            long rem = fo.accountBanUntil - now;
            o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
            o.banRemainingMs = rem;
            o.remainingAttempts = 0;
            o.terminal = true;
            o.kickReason = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
            o.kickKey = "unilogin.kick.accountTempBanned";
            o.rotate = false;
            audit.log("TEMP_BAN", "WARN", "SYSTEM", null, null, "account", a.usernameCanonical, null, "SUCCESS",
                    "ERR_ACCOUNT_TEMP_BANNED", Map.of("failedAttempts", fo.failedAttempts,
                            "threshold", config.bans.account.threshold, "windowSeconds", config.bans.account.windowSeconds,
                            "banSeconds", config.bans.account.banSeconds, "banUntil", fo.accountBanUntil));
            return o;
        }
        if (fo.ipBanUntil > now) {
            long rem = fo.ipBanUntil - now;
            o.code = ResultCode.ERR_IP_TEMP_BANNED.code();
            o.banRemainingMs = rem;
            o.remainingAttempts = 0;
            o.terminal = true;
            o.kickReason = ResultCode.ERR_IP_TEMP_BANNED.code();
            o.kickKey = "unilogin.kick.ipTempBanned";
            o.rotate = false;
            audit.log("TEMP_BAN", "WARN", "SYSTEM", null, null, "ip", s.ip, null, "SUCCESS",
                    "ERR_IP_TEMP_BANNED", Map.of("failedAttempts", config.bans.ip.threshold,
                            "threshold", config.bans.ip.threshold, "windowSeconds", config.bans.ip.windowSeconds,
                            "banSeconds", config.bans.ip.banSeconds, "banUntil", fo.ipBanUntil));
            return o;
        }
        o.code = ResultCode.ERR_INVALID_PASSWORD.code();
        o.remainingAttempts = newRemaining;
        if (newRemaining <= 0) {
            o.terminal = true;
            o.kickReason = ResultCode.ERR_TOO_MANY_ATTEMPTS.code();
            o.kickKey = "unilogin.kick.tooManyAttempts";
            o.rotate = false;
        } else {
            o.rotate = true;
        }
        return o;
    }

    private Outcome completeLoginOutcome(AuthSession s, Database.AccountRecord a, Database.LoginParams lp, Outcome o, Stage1Result r1) {
        Database.LoginResult lr;
        try {
            lr = db.completeLogin(lp);
        } catch (Database.StorageException e) {
            o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            o.rotate = true;
            o.retryAfterMs = 1000;
            o.failureEvent = true;
            return o;
        }
        switch (lr.status) {
            case OK: {
                o.code = 0;
                o.authMethod = ProtocolConstants.AUTH_METHOD_PASSWORD;
                o.authenticated = true;
                o.remainingAttempts = 0xFF;
                o.successEvent = true;
                o.apiMethod = AuthMethod.PASSWORD;
                o.authSource = AuthSource.valueOf(lr.account.authSource);
                o.account = lr.account;
                o.rotate = false;
                // RUNTIME §8 audit event enum: successful password login has no dedicated event
                // (covered by REGISTER / PASSWORD_CHANGE / LOGOUT / ADMIN_CMD where applicable).
                if (r1 != null && res(r1) == R_MIGRATE) {
                    audit.log("MIGRATION", "INFO", s.username, s.playerId.toString(), s.ip, "auto_password", s.username,
                            lr.account.uuid, "SUCCESS", null, Map.of("oldSource", "OFFLINE", "newSource", lr.account.authSource,
                                    "boundUuid", String.valueOf(lr.account.uuid)));
                }
                if (lp.renameLower != null) {
                    audit.log("PREMIUM_RENAME", "INFO", s.username, s.playerId.toString(), s.ip, "premium_rename",
                            s.username, lr.account.uuid, "SUCCESS", null,
                            Map.of("oldUsername", a.usernameCanonical, "newUsername", s.username));
                }
                return o;
            }
            case BANNED: {
                o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
                o.banRemainingMs = lr.banRemainingMs;
                o.remainingAttempts = 0;
                o.terminal = true;
                o.kickReason = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
                o.kickKey = "unilogin.kick.accountTempBanned";
                o.rotate = false;
                o.failureEvent = true;
                return o;
            }
            case IDENTITY_CONFLICT:
            case UUID_IN_USE: {
                o.code = ResultCode.ERR_IDENTITY_CONFLICT.code();
                o.terminal = true;
                o.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
                o.kickKey = "unilogin.kick.identityConflict";
                o.rotate = false;
                o.failureEvent = true;
                audit.log("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, s.ip,
                        lr.status == Database.AccountStatus.UUID_IN_USE ? "uuid_conflict" : "rename_conflict",
                        s.username, s.incomingUuid == null ? null : s.incomingUuid.toString(), "DENIED",
                        "ERR_IDENTITY_CONFLICT", Map.of("policy", config.premium.conflictPolicy));
                return o;
            }
            case HASH_CHANGED:
            case SOURCE_CHANGED: {
                // Credentials changed concurrently: do not admit; do not count a failure.
                o.code = ResultCode.ERR_INVALID_PASSWORD.code();
                o.rotate = true;
                o.failureEvent = true;
                return o;
            }
            default: {
                o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                o.rotate = true;
                o.retryAfterMs = 1000;
                o.failureEvent = true;
                return o;
            }
        }
    }

    private static int res(Stage1Result r1) {
        return r1.res == null ? 0 : r1.res.kind;
    }

    private Outcome stage2Register(AuthSession s, Stage1Result r1, Resolution res, long now, Outcome o) {
        String password = r1.password;
        PasswordPolicy.Rules rules = config.security.rules();
        boolean newOffline = res.kind == R_OFFLINE_NEW;
        boolean newUnknown = res.kind == R_UNKNOWN_NEW;
        boolean firstPassword = res.kind == R_FIRST_PASSWORD;
        if (!newOffline && !newUnknown && !firstPassword) {
            o.code = ResultCode.ERR_ALREADY_REGISTERED.code();
            o.rotate = true;
            return o;
        }
        // Password policy for NEW passwords: 4 -> 5 -> 6 -> 7 -> 8.
        String nameForPolicy = firstPassword && res.account != null ? res.account.usernameCanonical : s.username;
        ResultCode policyErr = PasswordPolicy.validateNewPassword(password, nameForPolicy, rules);
        if (policyErr != null) {
            o.code = policyErr.code();
            o.rotate = true;
            o.failureEvent = true;
            return o;
        }
        if (!config.registration.allowRegistration) {
            o.code = ResultCode.ERR_REGISTER_DISABLED.code();
            o.rotate = true;
            o.failureEvent = true;
            return o;
        }
        String newHash = PasswordHasher.hash(password, config.security.hash.bcryptCost, random);
        if (firstPassword) {
            Database.LoginParams lp = new Database.LoginParams();
            lp.accountId = res.account.id;
            lp.expectedPasswordHash = null;
            lp.expectedSource = res.account.authSource;
            lp.now = now;
            lp.ip = s.ip;
            lp.grantIpSession = false;
            lp.sessionExpireTime = 0;
            lp.newPasswordHash = newHash;
            if (res.rename) {
                lp.renameLower = res.renameLower;
                lp.renameCanonical = res.renameCanonical;
                lp.renameOfflineUuid = res.renameOffline;
            }
            Database.LoginResult lr;
            try {
                lr = db.completeLogin(lp);
            } catch (Database.StorageException e) {
                o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                o.rotate = true;
                o.retryAfterMs = 1000;
                o.failureEvent = true;
                return o;
            }
            if (lr.status == Database.AccountStatus.OK) {
                o.code = 0;
                o.action = ProtocolConstants.ACTION_REGISTER;
                o.authMethod = ProtocolConstants.AUTH_METHOD_PASSWORD;
                o.authenticated = true;
                o.remainingAttempts = 0xFF;
                o.successEvent = true;
                o.apiMethod = AuthMethod.PASSWORD;
                o.authSource = AuthSource.valueOf(lr.account.authSource);
                o.account = lr.account;
                o.rotate = false;
                audit.log("PASSWORD_CHANGE", "INFO", s.username, s.playerId.toString(), s.ip, "self_first_password",
                        s.username, lr.account.uuid, "SUCCESS", null, Map.of("firstPassword", true));
                return o;
            }
            if (lr.status == Database.AccountStatus.BANNED) {
                o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
                o.banRemainingMs = lr.banRemainingMs;
                o.remainingAttempts = 0;
                o.terminal = true;
                o.kickReason = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
                o.kickKey = "unilogin.kick.accountTempBanned";
                o.failureEvent = true;
                return o;
            }
            if (lr.status == Database.AccountStatus.IDENTITY_CONFLICT || lr.status == Database.AccountStatus.UUID_IN_USE) {
                o.code = ResultCode.ERR_IDENTITY_CONFLICT.code();
                o.terminal = true;
                o.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
                o.kickKey = "unilogin.kick.identityConflict";
                o.failureEvent = true;
                return o;
            }
            o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            o.rotate = true;
            o.retryAfterMs = 1000;
            o.failureEvent = true;
            return o;
        }
        // New account (OFFLINE or UNKNOWN)
        Database.RegisterParams rp = new Database.RegisterParams();
        rp.usernameLower = s.usernameLower;
        rp.usernameCanonical = s.username;
        rp.uuid = newUnknown ? s.incomingUuid.toString() : null;
        rp.offlineUuid = s.offlineUuid;
        rp.authSource = newUnknown ? "UNKNOWN" : "OFFLINE";
        rp.passwordHash = newHash;
        rp.registerIp = s.ip;
        rp.now = now;
        rp.maxAccountsPerIp = config.registration.maxAccountsPerIp;
        rp.ipLimitApplies = s.ipRegLimitAllowed && !config.registration.isIpWhitelisted(s.ip);
        rp.autoLogin = config.registration.autoLoginOnRegister;
        rp.sessionIp = null;
        rp.sessionExpireTime = 0;
        rp.pendingRestoreKey = s.playerKey();
        Database.RegisterResult rr;
        try {
            rr = db.register(rp);
        } catch (Database.StorageException e) {
            o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            o.rotate = true;
            o.retryAfterMs = 1000;
            o.failureEvent = true;
            return o;
        }
        if (rr.code == ResultCode.OK) {
            o.action = ProtocolConstants.ACTION_REGISTER;
            o.code = 0;
            o.registerEvent = true;
            o.trigger = RegistrationTrigger.SELF_REGISTER;
            o.authSource = AuthSource.valueOf(rr.account.authSource);
            o.account = rr.account;
            audit.log("REGISTER", "INFO", s.username, s.playerId.toString(), s.ip, "self", s.username, rr.account.uuid,
                    "SUCCESS", null, Map.of("authSource", rr.account.authSource, "registerIp", s.ip));
            if (config.registration.autoLoginOnRegister) {
                o.authMethod = ProtocolConstants.AUTH_METHOD_PASSWORD;
                o.authenticated = true;
                o.remainingAttempts = 0xFF;
                o.successEvent = true;
                o.apiMethod = AuthMethod.PASSWORD;
                o.rotate = false;
            } else {
                o.authMethod = 0;
                o.authenticated = false;
                o.remainingAttempts = 0xFF;
                o.successEvent = false;
                o.rotate = true;
                o.nextForm = ProtocolConstants.FORM_LOGIN;
            }
            return o;
        }
        if (rr.code == ResultCode.ERR_ALREADY_REGISTERED) {
            o.code = 3;
            o.rotate = true;
            o.failureEvent = true;
            o.nextForm = ProtocolConstants.FORM_LOGIN;
            return o;
        }
        if (rr.code == ResultCode.ERR_REGISTER_IP_LIMIT) {
            o.code = 22;
            o.rotate = true;
            o.failureEvent = true;
            return o;
        }
        o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
        o.rotate = true;
        o.retryAfterMs = 1000;
        o.failureEvent = true;
        return o;
    }

    // ------------------------------------------------------------------ auto login flow

    private void runAuto(AuthSession s, Resolution res) {
        ServerPlayer player = playerOf(s);
        if (player == null) {
            closeSession(s, "gone");
            return;
        }
        long token = ++s.attemptToken;
        s.inFlight = true;
        s.autoInFlight = true;
        s.state = AuthState.AUTHENTICATING;
        s.lastAcceptedAt = 0;
        boolean ipSession = res.ipSessionRenew;
        AuthMethod method = ipSession ? AuthMethod.IP_SESSION : AuthMethod.PREMIUM_AUTO;
        AuthSource preSource = res.kind == R_AUTO_PROVISION ? AuthSource.PREMIUM_VERIFIED
                : (ipSession ? AuthSource.OFFLINE : AuthSource.valueOf(res.account.authSource));
        boolean registrationAttempt = res.kind == R_AUTO_PROVISION;
        if (res.upgradePremium && preSource == AuthSource.UNKNOWN) {
            preSource = AuthSource.PREMIUM_VERIFIED;
        }
        // Require a valid current challenge only for the REQUIRE_ALL first-password path (handled before runAuto).
        UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(System.currentTimeMillis(), s.playerId, s.username,
                preSource, method, registrationAttempt);
        ApiRuntime.dispatch(pre);
        if (pre.isCancelled()) {
            emitFailure(s, 36, method, 0, 0);
            if (s.hello) {
                send(s, new Messages.Kick(ResultCode.ERR_PREAUTH_DENIED.code(), 0));
            }
            disconnect(player, "unilogin.kick.preauthDenied", Map.of());
            closeSession(s, "preauth-denied");
            return;
        }
        final boolean fIpSession = ipSession;
        try {
            authPool.execute(() -> {
                OutcomeContext ctx = autoDb(s, res, method, fIpSession);
                server.execute(() -> afterAuto(s, token, ctx));
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.autoInFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            s.attemptToken++;
            emitFailure(s, 13, method, 0, 0);
            if (s.hello) {
                send(s, new Messages.Error(ResultCode.ERR_SERVER_BUSY.code(), ProtocolConstants.PROTOCOL_VERSION, 500));
            }
            // Fall back to password challenge so the player can still log in.
            if (s.rsa != null) {
                s.remainingAttempts = config.auth.maxFailuresPerConnection;
                s.currentForm = ProtocolConstants.FORM_LOGIN;
                sendChallenge(s);
            }
        }
    }

    static final class OutcomeContext {
        Outcome outcome;
        boolean provisionOnly;
        Database.AccountRecord provisioned;
        AuthMethod method;
    }

    private OutcomeContext autoDb(AuthSession s, Resolution res, AuthMethod method, boolean ipSession) {
        OutcomeContext ctx = new OutcomeContext();
        ctx.method = method;
        Outcome o = new Outcome();
        o.action = 0;
        o.requestId = 0;
        o.remainingAttempts = 0xFF;
        o.failureEvent = true;
        o.failMethod = method;
        ctx.outcome = o;
        long now = System.currentTimeMillis();
        if (res.kind == R_AUTO_PROVISION) {
            Database.RegisterParams rp = new Database.RegisterParams();
            rp.usernameLower = s.usernameLower;
            rp.usernameCanonical = s.username;
            rp.uuid = s.incomingUuid.toString();
            rp.offlineUuid = s.offlineUuid;
            rp.authSource = "PREMIUM_VERIFIED";
            rp.passwordHash = null;
            rp.registerIp = s.ip;
            rp.now = now;
            rp.maxAccountsPerIp = 0;
            rp.ipLimitApplies = false;
            rp.autoLogin = false;
            rp.sessionIp = null;
            rp.sessionExpireTime = 0;
            rp.pendingRestoreKey = s.playerKey();
            try {
                Database.RegisterResult rr = db.register(rp);
                if (rr.code == ResultCode.OK) {
                    o.registerEvent = true;
                    o.trigger = RegistrationTrigger.PREMIUM_AUTO_PROVISION;
                    o.authSource = AuthSource.PREMIUM_VERIFIED;
                    audit.log("REGISTER", "INFO", s.username, s.playerId.toString(), s.ip, "premium_auto", s.username,
                            rr.account.uuid, "SUCCESS", null, Map.of("authSource", "PREMIUM_VERIFIED", "registerIp", s.ip));
                    if ("REQUIRE_ALL".equals(config.premium.policy)) {
                        ctx.provisionOnly = true;
                        ctx.provisioned = rr.account;
                        return ctx;
                    }
                    // Pre-auth for the auto-login grant was already dispatched with registrationAttempt=true.
                    // Complete login fields in the same flow.
                    Database.LoginParams lp = new Database.LoginParams();
                    lp.accountId = rr.accountId;
                    lp.expectedPasswordHash = null;
                    lp.expectedSource = "PREMIUM_VERIFIED";
                    lp.now = now;
                    lp.ip = s.ip;
                    lp.grantIpSession = false;
                    lp.sessionExpireTime = 0;
                    Database.LoginResult lr = db.completeLogin(lp);
                    if (lr.status == Database.AccountStatus.OK) {
                        o.code = 0;
                        o.authMethod = ProtocolConstants.AUTH_METHOD_PREMIUM_AUTO;
                        o.authenticated = true;
                        o.successEvent = true;
                        o.apiMethod = AuthMethod.PREMIUM_AUTO;
                        o.authSource = AuthSource.PREMIUM_VERIFIED;
                        o.account = lr.account;
                        o.remainingAttempts = 0xFF;
                        return ctx;
                    }
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                    return ctx;
                }
                if (rr.code == ResultCode.ERR_ALREADY_REGISTERED) {
                    // Concurrent provisioning: fall through to the bound-account path.
                    Database.AccountRecord existing = db.findAccountByUuid(s.incomingUuid.toString());
                    if (existing == null) {
                        o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                        return ctx;
                    }
                    res.kind = R_AUTO;
                    res.account = existing;
                } else {
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                    return ctx;
                }
            } catch (Database.StorageException e) {
                o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                return ctx;
            }
        }
        // Existing account auto login.
        Database.AccountRecord a = res.account;
        Database.LoginParams lp = new Database.LoginParams();
        lp.accountId = a.id;
        lp.expectedPasswordHash = null;
        lp.expectedSource = a.authSource;
        lp.now = now;
        lp.ip = s.ip;
        lp.grantIpSession = ipSession;
        if (ipSession) {
            lp.expectedSessionEpoch = a.sessionEpoch;
        }
        lp.sessionExpireTime = ipSession ? now + config.session.ipSession.ttlSeconds * 1000L : 0L;
        if (res.rename) {
            lp.renameLower = res.renameLower;
            lp.renameCanonical = res.renameCanonical;
            lp.renameOfflineUuid = res.renameOffline;
        }
        if (res.upgradePremium) {
            lp.upgradeSourceTo = "PREMIUM_VERIFIED";
        }
        try {
            Database.LoginResult lr = db.completeLogin(lp);
            switch (lr.status) {
                case OK:
                    o.code = 0;
                    o.authMethod = ipSession ? ProtocolConstants.AUTH_METHOD_IP_SESSION : ProtocolConstants.AUTH_METHOD_PREMIUM_AUTO;
                    o.authenticated = true;
                    o.successEvent = true;
                    o.apiMethod = ipSession ? AuthMethod.IP_SESSION : AuthMethod.PREMIUM_AUTO;
                    o.authSource = AuthSource.valueOf(lr.account.authSource);
                    o.account = lr.account;
                    o.remainingAttempts = 0xFF;
                    if (lp.renameLower != null) {
                        audit.log("PREMIUM_RENAME", "INFO", s.username, s.playerId.toString(), s.ip, "premium_rename",
                                s.username, lr.account.uuid, "SUCCESS", null,
                                Map.of("oldUsername", a.usernameCanonical, "newUsername", s.username));
                    }
                    return ctx;
                case BANNED:
                    o.code = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
                    o.banRemainingMs = lr.banRemainingMs;
                    o.authMethod = 0;
                    o.remainingAttempts = 0;
                    o.terminal = true;
                    o.kickReason = ResultCode.ERR_ACCOUNT_TEMP_BANNED.code();
                    o.kickKey = "unilogin.kick.accountTempBanned";
                    return ctx;
                case IDENTITY_CONFLICT:
                case UUID_IN_USE:
                    o.code = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    o.authMethod = 0;
                    o.remainingAttempts = 0;
                    o.terminal = true;
                    o.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    o.kickKey = "unilogin.kick.identityConflict";
                    return ctx;
                case SOURCE_CHANGED:
                case HASH_CHANGED:
                    o.code = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    o.authMethod = 0;
                    o.remainingAttempts = 0;
                    o.terminal = true;
                    o.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    o.kickKey = "unilogin.kick.identityConflict";
                    return ctx;
                default:
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                    return ctx;
            }
        } catch (Database.StorageException e) {
            o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            return ctx;
        }
    }

    private void afterAuto(AuthSession s, long token, OutcomeContext ctx) {
        if (sessions.get(s.playerId) != s || s.closed || s.attemptToken != token) {
            return;
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            closeSession(s, "gone");
            return;
        }
        Outcome o = ctx.outcome;
        if (ctx.provisionOnly) {
            // PREMIUM account auto-provisioned; REQUIRE_ALL: lock and wait for first-password via /register.
            s.account = ctx.provisioned;
            s.currentForm = ProtocolConstants.FORM_REGISTER;
            s.inFlight = false;
            s.autoInFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            s.remainingAttempts = config.auth.maxFailuresPerConnection;
            if (o.registerEvent) {
                ApiRuntime.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), s.playerId, s.username,
                        AuthSource.PREMIUM_VERIFIED, RegistrationTrigger.PREMIUM_AUTO_PROVISION));
            }
            s.graceDeadline = System.currentTimeMillis() + config.protocol.noClientGraceTicks * 50L;
            sendChallenge(s);
            return;
        }
        if (o.code == 0 && o.authenticated) {
            // Events (Register -> AuthSuccess) then state + active OK + unlock; recovery runs first
            // when a pending_restore row is armed for this episode.
            if (o.registerEvent) {
                ApiRuntime.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), s.playerId, s.username,
                        o.authSource == null ? AuthSource.PREMIUM_VERIFIED : o.authSource,
                        o.trigger == null ? RegistrationTrigger.PREMIUM_AUTO_PROVISION : o.trigger));
            }
            o.action = 0;
            o.requestId = 0;
            if (s.restoreArmed) {
                beginRestoreBeforeAuth(s, player, o, false, 0, 0, true, token);
            } else {
                finalizeAuthSuccess(s, player, o, false, 0, 0, true);
            }
            return;
        }
        // Auto login failed -> Fail-Closed: kick / fall back.
        s.inFlight = false;
        s.autoInFlight = false;
        s.state = AuthState.UNAUTHENTICATED;
        s.attemptToken++;
        if (o.terminal || o.code == ResultCode.ERR_STORAGE_UNAVAILABLE.code() || o.code == ResultCode.ERR_IDENTITY_CONFLICT.code()) {
            ServerPlayer p = playerOf(s);
            if (p != null) {
                if (s.hello) {
                    send(s, new Messages.Kick(o.kickReason == 0 ? ResultCode.ERR_STORAGE_UNAVAILABLE.code() : o.kickReason, o.banRemainingMs));
                }
                String key = o.kickKey != null ? o.kickKey : "unilogin.kick.storageUnavailable";
                Map<String, Object> args = o.banRemainingMs > 0 ? minutesArgs(o.banRemainingMs) : Map.of();
                disconnect(p, key, args);
            }
            closeSession(s, "auto-failed");
        } else {
            // Non-terminal failure: send a new Challenge so password login remains possible.
            emitFailure(s, o.code, o.failMethod == null ? AuthMethod.PREMIUM_AUTO : o.failMethod, 0, 0);
            s.remainingAttempts = config.auth.maxFailuresPerConnection;
            s.currentForm = ProtocolConstants.FORM_LOGIN;
            sendChallenge(s);
        }
    }

    // ------------------------------------------------------------------ outcome application (main thread)

    private void emitFailure(AuthSession s, int code, AuthMethod method, int failedAttempts, long banRemainingMs) {
        if (s == null) {
            return;
        }
        AuthFailureReason reason = AuthFailureReason.fromProtocolCode(code);
        if (reason == AuthFailureReason.OTHER) {
            return;
        }
        try {
            ApiRuntime.dispatch(new UniLoginAuthFailureEvent(System.currentTimeMillis(), s.playerId, s.username,
                    method == null ? AuthMethod.PASSWORD : method, reason, failedAttempts, banRemainingMs));
        } catch (Throwable t) {
            LOG.debug("[UniLogin] failure event dispatch error: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * Hardening: registration failure codes that consume the shared per-connection attempt budget
     * (same budget as login failures). Infrastructure/state errors (rate limit, request in flight,
     * server busy, storage, identity conflict, protocol, already-authenticated, usage errors...)
     * are NOT counted.
     */
    static boolean registerFailureCounts(int code) {
        return code == ResultCode.ERR_PASSWORD_TOO_SHORT.code()
                || code == ResultCode.ERR_PASSWORD_TOO_LONG.code()
                || code == ResultCode.ERR_PASSWORD_CHARSET.code()
                || code == ResultCode.ERR_PASSWORD_EQUALS_USERNAME.code()
                || code == ResultCode.ERR_PASSWORD_WEAK.code()
                || code == ResultCode.ERR_CONFIRM_MISMATCH.code()
                || code == ResultCode.ERR_USERNAME_MISMATCH.code()
                || code == ResultCode.ERR_ALREADY_REGISTERED.code()
                || code == ResultCode.ERR_REGISTER_DISABLED.code()
                || code == ResultCode.ERR_REGISTER_IP_LIMIT.code();
    }
    private void applyOutcome(AuthSession s, long token, Outcome o) {
        if (sessions.get(s.playerId) != s || s.closed || s.attemptToken != token || s.state != AuthState.AUTHENTICATING) {
            return;
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            closeSession(s, "gone");
            return;
        }
        long now = System.currentTimeMillis();
        // Keep this attempt reserved while pending_restore is applied, saved and consumed.
        s.inFlight = o.code == 0 && o.authenticated && s.restoreArmed;
        s.autoInFlight = false;
        boolean fromCommand = o.fromCommand || s.pendingFromCommand;
        s.pendingFromCommand = false;
        long requestId = o.requestId != 0 ? o.requestId : s.pendingRequestId;
        int action = o.action;

        if (o.code == 0) {
            // ---- success path
            if (o.registerEvent) {
                ApiRuntime.dispatch(new UniLoginRegisterEvent(now, s.playerId, s.username,
                        o.authSource == null ? AuthSource.OFFLINE : o.authSource,
                        o.trigger == null ? RegistrationTrigger.SELF_REGISTER : o.trigger));
            }
            if (o.authenticated) {
                if (s.restoreArmed) {
                    // pending_restore recovery must fully succeed (apply + force-save + row delete)
                    // before the player may be admitted; failures kick with ERR_RESTORE_FAILED (37).
                    beginRestoreBeforeAuth(s, player, o, fromCommand, requestId, action, false, token);
                } else {
                    finalizeAuthSuccess(s, player, o, fromCommand, requestId, action, false);
                }
            } else {
                // register-only success (autoLoginOnRegister=false)
                s.state = AuthState.UNAUTHENTICATED;
                s.remainingAttempts = config.auth.maxFailuresPerConnection;
                s.currentForm = ProtocolConstants.FORM_LOGIN;
                if (fromCommand) {
                    chat(player, "unilogin.chat.register.successLoginRequired", Map.of());
                } else {
                    send(s, new Messages.AuthResult(action, requestId, 0, 0xFF, 0, 0, 0));
                }
                if (o.rotate) {
                    rotateChallenge(s);
                    if (s.hello && s.mode == ProtocolConstants.UI_GUI) {
                        sendOpenGui(s, ProtocolConstants.OPEN_REASON_INITIAL);
                    }
                }
            }
            return;
        }

        // ---- failure path
        s.state = AuthState.UNAUTHENTICATED;
        // Hardening: registration failures share the per-connection attempt budget with login
        // failures. Counted register failures decrement remainingAttempts; at 0 the normal error
        // feedback is sent first (below) and the terminal block then sends KICK(25) + disconnect.
        boolean registerFailure = action == ProtocolConstants.ACTION_REGISTER && registerFailureCounts(o.code);
        if (registerFailure) {
            int remaining = Math.max(0, s.remainingAttempts - 1);
            s.remainingAttempts = remaining;
            o.remainingAttempts = remaining;
            o.hasNewRemaining = true;
            o.newRemainingAttempts = remaining;
            if (remaining == 0) {
                o.terminal = true;
                o.kickReason = ResultCode.ERR_TOO_MANY_ATTEMPTS.code();
                o.kickKey = "unilogin.kick.tooManyAttempts";
                o.rotate = false;
            }
        } else if (o.hasNewRemaining) {
            s.remainingAttempts = Math.max(0, o.newRemainingAttempts);
        }
        if (o.code == ResultCode.ERR_ALREADY_REGISTERED.code()) {
            // "This account is already registered. Please log in.": the follow-up OpenGui must
            // open the LOGIN form, not the stale REGISTER form (the stage1 register path never
            // sets nextForm), otherwise the client is stuck on Register with a login error.
            o.nextForm = ProtocolConstants.FORM_LOGIN;
        }
        if (o.nextForm != 0) {
            s.currentForm = o.nextForm;
        }
        if (o.failureEvent) {
            emitFailure(s, o.code, o.failMethod == null ? AuthMethod.PASSWORD : o.failMethod,
                    o.failedAttemptsForEvent, o.banRemainingMs);
        }
        int retry = o.retryAfterMs;
        if (o.code == ResultCode.ERR_INVALID_PASSWORD.code() && !o.terminal && config.protocol.minSubmitIntervalMs > 0) {
            long rem = s.lastAcceptedAt + config.protocol.minSubmitIntervalMs - now;
            retry = (int) Math.max(0, Math.min(5000, rem));
        }
        if (fromCommand) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("millis", Math.max(1, retry));
            args.put("min", config.security.password.minLength);
            args.put("max", config.security.password.maxLength);
            args.put("limit", config.registration.maxAccountsPerIp);
            args.put("minutes", Math.max(1, (o.banRemainingMs + 59_999L) / 60_000L));
            String key = o.commandMessageKey != null ? o.commandMessageKey : errorKeyFor(o.code);
            chat(player, key, args);
        } else {
            send(s, new Messages.AuthResult(action, requestId, o.code, Math.max(0, Math.min(255, o.remainingAttempts)),
                    retry, o.banRemainingMs, 0));
        }
        if (o.terminal) {
            int kickReason = o.kickReason != 0 ? o.kickReason : o.code;
            if (s.hello) {
                send(s, new Messages.Kick(kickReason, o.banRemainingMs));
            }
            String key = o.kickKey != null ? o.kickKey : kickKeyFor(kickReason);
            Map<String, Object> args = new LinkedHashMap<>();
            long ban = o.banRemainingMs;
            if (ban > 0) {
                args.putAll(minutesArgs(ban));
            }
            args.put("seconds", remainingAuthSeconds(s));
            disconnect(player, key, args);
            closeSession(s, "terminal:" + kickReason);
            return;
        }
        if (o.rotate) {
            rotateChallenge(s);
            if (s.hello && s.mode == ProtocolConstants.UI_GUI && s.state == AuthState.UNAUTHENTICATED) {
                sendOpenGui(s, ProtocolConstants.OPEN_REASON_INITIAL);
            }
        }
    }

    // ------------------------------------------------------------------ tick

    public void onTick(MinecraftServer ms) {
        if (server == null) {
            return;
        }
        try {
            ProtectionManager.tick(ms, this);
        } catch (Throwable t) {
            // Hardening: a protection tick fault must never skip the timeout/kick loop below.
            LOG.debug("[UniLogin] protection tick failed: {}", t.getClass().getSimpleName());
        }
        if (sessions.isEmpty()) {
            maybeMaintenance(ms);
            return;
        }
        long now = System.currentTimeMillis();
        for (AuthSession s : new ArrayList<>(sessions.values())) {
            if (s.closed) {
                continue;
            }
            if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
                continue;
            }
            ServerPlayer p = playerOf(s);
            if (p == null) {
                closeSession(s, "offline");
                continue;
            }
            if (now >= s.authDeadline) {
                timeoutSession(s, p);
                continue;
            }
            if (s.state == AuthState.UNAUTHENTICATED) {
                if (!s.hello && !s.graceDegraded && s.rsa != null && s.currentNonce != null && now >= s.graceDeadline) {
                    s.graceDegraded = true;
                    s.clientCompatible = false;
                    if (s.mode == 0) {
                        s.mode = ProtocolConstants.UI_CHAT;
                    }
                    sendChatGuide(s, false);
                }
                int reminderInterval = config.protocol.chatReminderIntervalSeconds;
                if (forcedChatChannels(s)) {
                    // LOGIN_MODE §3.1 forced CHAT (independent channels): titleOn=showTitle regardless of
                    // interval / chatReminderDisplay; chatOn=showChat with its own chatReminderAt schedule.
                    boolean showTitle = config.ui.chatLogin.showTitle;
                    boolean showChat = config.ui.chatLogin.showChat;
                    if (showTitle) {
                        ServerPlayer rp = playerOf(s);
                        if (!s.titleShown || s.titleForm != s.currentForm) {
                            sendPersistentTitleStart(s, rp); // also refreshes titleText / form title
                        } else {
                            int sec = remainingAuthSeconds(s);
                            int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
                            boolean changed = sec != s.titleSeconds || attempts != s.titleAttempts;
                            if (changed || now >= s.nextReminderAt) {
                                sendTitleActionbarRefresh(s, rp, sec, attempts);
                            }
                        }
                    } else if (s.titleShown) {
                        clearTitle(s, playerOf(s));
                    }
                    if (showChat && reminderInterval > 0 && now >= s.chatReminderAt) {
                        sendChatReminder(s, playerOf(s));
                    }
                    s.reminderActive = LoginModePolicy.chatReminderActive(config.ui.loginMode, showTitle, showChat, reminderInterval);
                } else {
                    boolean reminderOn = ClientViewPolicy.reminderEnabled(reminderInterval);
                    if (!reminderOn) {
                        clearTitle(s, playerOf(s));
                    } else if (ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, reminderInterval)) {
                        // task-40/69: persistent coloured title + command subtitle + per-second actionbar
                        // (Time left / Attempts left) while CHAT & unauthenticated.
                        if (s.mode == ProtocolConstants.UI_CHAT) {
                            ServerPlayer rp = playerOf(s);
                            if (!s.titleShown || s.titleForm != s.currentForm) {
                                sendPersistentTitleStart(s, rp);
                            } else {
                                int sec = remainingAuthSeconds(s);
                                int attempts = ReminderStyle.remainingAttemptsForDisplay(s.remainingAttempts);
                                boolean changed = sec != s.titleSeconds || attempts != s.titleAttempts;
                                if (changed || now >= s.nextReminderAt) {
                                    sendTitleActionbarRefresh(s, rp, sec, attempts);
                                }
                            }
                        } else if (s.titleShown) {
                            clearTitle(s, playerOf(s));
                        }
                    } else {
                        // task-38 display=chat: unchanged periodic short chat reminder, never a title.
                        if (s.titleShown) {
                            clearTitle(s, playerOf(s));
                        }
                        if (s.mode == ProtocolConstants.UI_CHAT && s.reminderActive && now >= s.nextReminderAt) {
                            sendChatReminder(s, playerOf(s));
                        }
                    }
                }
                if (s.currentNonce != null && !s.inFlight && s.rsa != null && now >= s.challengeExpiresAt
                        && now < s.authDeadline) {
                    rotateChallenge(s);
                }
            }
        }
        maybeMaintenance(ms);
    }

    private void maybeMaintenance(MinecraftServer ms) {
        long now = System.currentTimeMillis();
        long intervalMs = config.storage.maintenanceIntervalHours * 3_600_000L;
        if (now - lastMaintenanceAt < intervalMs || db == null || !storageOk) {
            return;
        }
        lastMaintenanceAt = now;
        try {
            authPool.execute(() -> {
                try {
                    db.cleanupExpiredIpBans(System.currentTimeMillis(), config.bans.ip.windowSeconds * 1000L);
                } catch (Throwable ignored) {
                    // non-fatal background maintenance
                }
            });
        } catch (RejectedExecutionException ignored) {
            // skip this round
        }
    }

    private void timeoutSession(AuthSession s, ServerPlayer p) {
        LOG.debug("[UniLogin][diag] timeoutSession user={} state={} hello={} rsa={} currentNonce={} attemptToken={}",
                s.username, s.state, s.hello, s.rsa != null, s.currentNonce != null, s.attemptToken);
        emitFailure(s, ResultCode.ERR_IDLE_TIMEOUT.code(), AuthMethod.PASSWORD, 0, 0);
        if (s.hello && s.clientCompatible) {
            send(s, new Messages.Kick(ResultCode.ERR_IDLE_TIMEOUT.code(), 0));
        }
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("seconds", config.protocol.authTimeoutSeconds);
        disconnect(p, "unilogin.kick.timeout", args);
        closeSession(s, "timeout");
    }

    // ------------------------------------------------------------------ guards called by mixins

    void closeSessionPublic(AuthSession s, String reason) {
        closeSession(s, reason);
    }

    void emitFailurePublic(AuthSession s, int code, AuthMethod method, int failedAttempts, long banRemainingMs) {
        emitFailure(s, code, method, failedAttempts, banRemainingMs);
    }

    /**
     * task-73: look-only movement packets for locked players are allowed through to vanilla so the
     * camera / yaw / pitch updates normally; the protection anchor orientation is kept in sync so a
     * later position snap-back or tick pull-back never resets the player's view.
     */
    public void onLookPacket(ServerPlayer player, float yaw, float pitch) {
        // task-196: only the server thread may mutate the anchor look; off-thread callers return.
        final net.minecraft.server.MinecraftServer lookServer = player == null || player.level() == null
                ? null : player.level().getServer();
        if (lookServer == null || !MoveGuardPolicy.mayHandleOnCurrentThread(lookServer.isSameThread())) {
            return;
        }
        if (player == null) {
            return;
        }
        AuthSession s = sessions.get(player.getUUID());
        if (s == null || s.closed || !s.anchored) {
            return;
        }
        if (Float.isFinite(yaw) && Float.isFinite(pitch)) {
            s.anchorYaw = yaw;
            s.anchorPitch = pitch;
        }
    }

    /**
     * Called from the movement-packet mixin for a locked position-changing packet (cancelled, then
     * snapped back). task-73: in void isolation there is NO 250ms throttle — every position change
     * is snapped back immediately while preserving the player's current look; non-void lockdown
     * keeps its legacy 250ms correction throttle. Velocity/fall are cleared on void snap-back.
     */
    public void onMovePacket(ServerPlayer player, double x, double y, double z, float yaw, float pitch) {
        // task-196: HEAD hooks call this from the Netty thread before ensureRunningOnSameThread.
        // Never mutate anchor/camera or teleport off-thread; the mixin returns without cancelling
        // so vanilla re-dispatches on the server thread, where this guard runs again.
        final net.minecraft.server.MinecraftServer moveServer = player == null || player.level() == null
                ? null : player.level().getServer();
        if (moveServer == null || !MoveGuardPolicy.mayHandleOnCurrentThread(moveServer.isSameThread())) {
            return;
        }
        AuthSession s = sessions.get(player.getUUID());
        if (s == null || s.closed || !s.anchored) {
            return;
        }
        long now = System.currentTimeMillis();
        float safeYaw = Float.isFinite(yaw) ? yaw : s.anchorYaw;
        float safePitch = Float.isFinite(pitch) ? pitch : s.anchorPitch;
        // Position+look packets may carry a new camera angle: adopt it (never reset the view).
        if (Float.isFinite(yaw) && Float.isFinite(pitch)) {
            s.anchorYaw = yaw;
            s.anchorPitch = pitch;
        }
        if (IsolationPolicy.movementFrozen(s.anchored, s.isolationVoidActive)) {
            boolean moved = IsolationPolicy.movedBeyond(x, y, z, s.anchorX, s.anchorY, s.anchorZ,
                    IsolationPolicy.VOID_MOVE_EPSILON);
            if (moved) {
                s.lastCorrectionAt = now;
                try {
                    player.setYRot(safeYaw);
                    player.setXRot(safePitch);
                    player.connection.teleport(s.anchorX, s.anchorY, s.anchorZ, safeYaw, safePitch);
                } catch (Throwable ignored) {
                    // tick enforcement will retry on the very next tick
                }
                player.setDeltaMovement(0.0, 0.0, 0.0);
                player.fallDistance = 0f;
                player.setOnGround(true);
            }
            return;
        }
        if (now - s.lastCorrectionAt < 250) {
            return;
        }
        boolean moved = Math.abs(x - s.anchorX) > 0.001 || Math.abs(y - s.anchorY) > 0.001 || Math.abs(z - s.anchorZ) > 0.001;
        if (moved) {
            s.lastCorrectionAt = now;
            try {
                player.setYRot(safeYaw);
                player.setXRot(safePitch);
                player.connection.teleport(s.anchorX, s.anchorY, s.anchorZ, safeYaw, safePitch);
            } catch (Throwable ignored) {
                // tick enforcement will retry
            }
        }
    }

    /**
     * Anti-impersonation check run BEFORE vanilla PlayerManager.onPlayerConnect kicks a duplicate.
     * Returns true when the incoming connection was rejected (never touching the online player).
     */
    public boolean rejectDuplicateConnection(net.minecraft.network.Connection connection, ServerPlayer incoming) {
        if (server == null || config == null || incoming == null) {
            return false;
        }
        if (isLoginExempt(server, incoming.getGameProfile())) {
            return false;
        }
        String name = incoming.getGameProfile().name();
        String lower = name.toLowerCase(Locale.ROOT);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p == incoming) {
                continue;
            }
            if (p.getUUID().equals(incoming.getUUID()) || p.getGameProfile().name().equalsIgnoreCase(name)) {
                String loc = i18n.defaultLocale();
                try {
                    connection.disconnect(ChatFx.plain(i18n.format(loc, "unilogin.kick.alreadyOnline", Map.of())));
                } catch (Throwable t) {
                    LOG.debug("[UniLogin] duplicate-connection disconnect failed: {}", t.getClass().getSimpleName());
                }
                String ip = null;
                try {
                    ip = IpUtil.normalize(incoming.getIpAddress());
                } catch (Throwable ignored) {
                    // ignore
                }
                audit.log("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, ip, "already_online", name,
                        incoming.getUUID().toString(), "DENIED", "ERR_ALREADY_ONLINE",
                        Map.of("username", name, "policy", "ANTI_IMPERSONATION"));
                LOG.info("[UniLogin] rejected duplicate connection for {} (existing session kept)", lower);
                return true;
            }
        }
        return false;
    }

    /**
     * task-81 P1 (26.4.1 configuration stage): reject a duplicate login BEFORE vanilla
     * {@code ServerConfigurationPacketListenerImpl.handleConfigurationFinished} runs its
     * {@code PlayerList.getPlayer(uuid) != null -> disconnect(DUPLICATE_LOGIN)} check (that would
     * kick the EXISTING session before any player-connect guard can act). Called at HEAD of
     * {@code handleConfigurationFinished}. Only the NEW connection is disconnected with the
     * localized already-online message; the existing session (void-locked or authenticated) is
     * never touched. Matches UUID or case-insensitive username. Normal reconnects (old session
     * removed), dormant online-mode and LAN-without-auth are unaffected.
     */
    public boolean rejectDuplicateLogin(net.minecraft.network.Connection connection,
                                        com.mojang.authlib.GameProfile profile,
                                        MinecraftServer loginServer) {
        if (loginServer == null || profile == null || config == null) {
            return false;
        }
        if (isLoginExempt(loginServer, profile)) {
            return false;
        }
        String name = profile.name();
        if (name == null || name.isEmpty()) {
            return false;
        }
        UUID uuid = profile.id();
        String lower = name.toLowerCase(Locale.ROOT);
        try {
            // LOW-2: check thread-safe sessions map first (covers pre-join/locked/active sessions).
            for (AuthSession s : sessions.values()) {
                if (s == null || s.closed) {
                    continue;
                }
                boolean sameUuid = uuid != null && uuid.equals(s.playerId);
                boolean sameName = s.usernameLower != null && s.usernameLower.equals(lower);
                if (!sameUuid && !sameName) {
                    continue;
                }
                String loc = i18n.defaultLocale();
                if (connection != null) {
                    try {
                        connection.disconnect(ChatFx.plain(i18n.format(loc, "unilogin.kick.alreadyOnline", Map.of())));
                    } catch (Throwable t) {
                        LOG.debug("[UniLogin] duplicate-login disconnect failed: {}", t.getClass().getSimpleName());
                    }
                }
                String ip = null;
                if (connection != null) {
                    try {
                        if (connection.getRemoteAddress() instanceof java.net.InetSocketAddress isa && isa.getAddress() != null) {
                            ip = IpUtil.normalize(isa.getAddress().getHostAddress());
                        }
                    } catch (Throwable ignored) {
                        // ignore
                    }
                }
                audit.log("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, ip, "already_online", name,
                        uuid == null ? s.playerId.toString() : uuid.toString(), "DENIED", "ERR_ALREADY_ONLINE",
                        Map.of("username", name, "policy", "ANTI_IMPERSONATION"));
                LOG.info("[UniLogin] rejected duplicate connection for {} before login (existing session kept)", lower);
                return true;
            }
            if (loginServer.isSameThread()) {
                for (ServerPlayer p : loginServer.getPlayerList().getPlayers()) {
                    if (p == null) {
                        continue;
                    }
                    boolean sameUuid = uuid != null && uuid.equals(p.getUUID());
                    boolean sameName = p.getGameProfile().name() != null && p.getGameProfile().name().equalsIgnoreCase(name);
                    if (!sameUuid && !sameName) {
                        continue;
                    }
                    String loc = i18n.defaultLocale();
                    if (connection != null) {
                        try {
                            connection.disconnect(ChatFx.plain(i18n.format(loc, "unilogin.kick.alreadyOnline", Map.of())));
                        } catch (Throwable t) {
                            LOG.debug("[UniLogin] duplicate-login disconnect failed: {}", t.getClass().getSimpleName());
                        }
                    }
                    String ip = null;
                    if (connection != null) {
                        try {
                            if (connection.getRemoteAddress() instanceof java.net.InetSocketAddress isa && isa.getAddress() != null) {
                                ip = IpUtil.normalize(isa.getAddress().getHostAddress());
                            }
                        } catch (Throwable ignored) {
                            // ignore
                        }
                    }
                    audit.log("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, ip, "already_online", name,
                            uuid == null ? p.getUUID().toString() : uuid.toString(), "DENIED", "ERR_ALREADY_ONLINE",
                            Map.of("username", name, "policy", "ANTI_IMPERSONATION"));
                    LOG.info("[UniLogin] rejected duplicate connection for {} before login (existing session kept)", lower);
                    return true;
                }
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] duplicate-login pre-check failed: {}", t.getClass().getSimpleName());
        }
        return false;
    }

    /**
     * task-81 & LOW-2 (26.4.1 login hello stage): pre-verification duplicate check at login HELLO
     * runs on the Netty thread, so it reads ONLY the thread-safe {@link #sessions} ConcurrentHashMap
     * (never the non-thread-safe {@code PlayerList.getPlayers()} ArrayList).
     */
    public boolean rejectDuplicateLoginIdentity(String name, UUID uuid) {
        if (server == null || config == null || name == null || name.isEmpty()) {
            return false;
        }
        // A HELLO name or UUID alone cannot establish ownership of the integrated world.
        if (isLoginExempt(server, null)) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        try {
            for (AuthSession s : sessions.values()) {
                if (s == null || s.closed) {
                    continue;
                }
                boolean sameUuid = uuid != null && uuid.equals(s.playerId);
                boolean sameName = s.usernameLower != null && s.usernameLower.equals(lower);
                if (!sameUuid && !sameName) {
                    continue;
                }
                audit.log("IDENTITY_CONFLICT", "WARN", "SYSTEM", null, null, "already_online", name,
                        sameUuid ? uuid.toString() : s.playerId.toString(), "DENIED", "ERR_ALREADY_ONLINE",
                        Map.of("username", name, "policy", "ANTI_IMPERSONATION"));
                LOG.info("[UniLogin] rejected duplicate connection for {} at login hello (existing session kept)", lower);
                return true;
            }
        } catch (Throwable t) {
            LOG.debug("[UniLogin] duplicate-login hello pre-check failed: {}", t.getClass().getSimpleName());
        }
        return false;
    }

    // ------------------------------------------------------------------ chat & command guards (called by mixins/events)

    public boolean isLocked(UUID playerId) {
        AuthSession s = sessions.get(playerId);
        return s != null && !s.closed && (s.state == AuthState.UNAUTHENTICATED || s.state == AuthState.AUTHENTICATING);
    }

    // ------------------------------------------------------------------ block/inventory prediction resync (task-36)

    /** Sends the authoritative server block state at {@code pos} to the player to correct client prediction. */
    public void resyncBlock(ServerPlayer player, BlockPos pos) {
        if (player == null || pos == null) {
            return;
        }
        // task-196 P2 & H-07: HEAD hooks may call resync from the Netty thread; block-state reads and
        // packet writes must run on the server thread. Defer off-thread calls.
        net.minecraft.server.MinecraftServer srv = server;
        if (srv != null && MoveGuardPolicy.shouldDeferResync(srv.isSameThread())) {
            try {
                srv.execute(() -> resyncBlock(player, pos));
            } catch (Throwable ignored) {
                // server stopping/connection closing: best-effort resync
            }
            return;
        }
        if (srv != null && !srv.isSameThread()) {
            return;
        }
        try {
            ServerLevel world = player.level();
            if (world == null) {
                return;
            }
            // H-07: bound reach (<= 16 blocks) and require already-loaded chunk so a locked client
            // cannot trigger unbounded arbitrary-coordinate chunk loading via forged packet coords.
            if (pos.distToCenterSqr(player.getX(), player.getY(), player.getZ()) > 16.0 * 16.0) {
                return;
            }
            if (!world.hasChunkAt(pos)) {
                return;
            }
            BlockState state = world.getBlockState(pos);
            player.connection.send(new ClientboundBlockUpdatePacket(pos, state));
        } catch (Throwable t) {
            LOG.debug("[UniLogin] block resync failed: {}", t.getClass().getSimpleName());
        }
    }

    /** Full player-inventory sync to undo predicted item consumption/placement/swap/drop. */
    public void resyncInventory(ServerPlayer player) {
        if (player == null) {
            return;
        }
        // task-196 P2: defer off-thread inventory resync to the server thread.
        net.minecraft.server.MinecraftServer srv = server;
        if (srv != null && MoveGuardPolicy.shouldDeferResync(srv.isSameThread())) {
            try {
                srv.execute(() -> resyncInventory(player));
            } catch (Throwable ignored) {
                // server stopping/connection closing: best-effort resync
            }
            return;
        }
        try {
            player.inventoryMenu.sendAllDataToRemote();
        } catch (Throwable t) {
            LOG.debug("[UniLogin] inventory resync failed: {}", t.getClass().getSimpleName());
        }
    }

    private void resyncBlockAndNeighbors(ServerPlayer player, BlockPos pos) {
        if (pos == null) {
            return;
        }
        resyncBlock(player, pos);
        for (Direction d : Direction.values()) {
            resyncBlock(player, pos.relative(d));
        }
    }

    /**
     * After a locked (unauthenticated) PlayerAction packet was cancelled: send authoritative block
     * state for break/abort/stop actions (fixes predicted ghost holes for clients without the mod)
     * or resync the inventory for drop/swap/release-use predictions.
     */
    public void onBlockedPlayerAction(ServerPlayer player, ServerboundPlayerActionPacket.Action action, BlockPos pos) {
        if (player == null || action == null) {
            return;
        }
        if (action == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                || action == ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK
                || action == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK) {
            resyncBlock(player, pos);
            if (pos != null) {
                resyncBlock(player, pos.above());
                resyncBlock(player, pos.below());
            }
        } else {
            resyncInventory(player);
        }
    }

    /** After a locked block interaction (place/use) was cancelled: resync clicked/adjacent blocks + inventory. */
    public void onBlockedInteractBlock(ServerPlayer player, BlockHitResult hit) {
        if (player == null || hit == null) {
            return;
        }
        BlockPos clicked = hit.getBlockPos();
        resyncBlock(player, clicked);
        resyncBlockAndNeighbors(player, clicked.relative(hit.getDirection()));
        resyncInventory(player);
    }

    /** After a locked item use was cancelled: undo predicted consumption/charge changes. */
    public void onBlockedInteractItem(ServerPlayer player) {
        resyncInventory(player);
    }

    public boolean isLockedPlayer(ServerPlayer player) {
        return player != null && isLocked(player.getUUID());
    }

    /** Non-command chat from a locked player is cancelled and never broadcast/logged. */
    public boolean onChatMessage(ServerPlayer player, String content) {
        if (!isLockedPlayer(player)) {
            return true;
        }
        chat(player, "unilogin.chat.missingSlash", Map.of());
        return false;
    }

    /**
     * task-71 i18n: ClientSettings may arrive late (no-mod/vanilla clients, or after a language
     * change). If the effective display locale actually changes while an unauthenticated CHAT
     * persistent title is active (title mode, interval &gt; 0), immediately rebuild the persistent
     * title + command subtitle + actionbar in the new locale. Countdown deadline and real
     * remainingAttempts are untouched, and no chat guide is re-sent. GUI / authenticated /
     * display=chat / interval=0 sessions are never sent a title/actionbar here.
     * Runs on the server thread from the onClientSettings hook.
     */
    public void onClientLocale(ServerPlayer player, String language) {
        if (player == null) {
            return;
        }
        AuthSession s = sessions.get(player.getUUID());
        if (s == null || s.closed || language == null) {
            return;
        }
        String norm = I18n.normalizeLocale(language);
        if (norm.isEmpty() || norm.length() > 32 || norm.equals(s.clientLocale)) {
            return;
        }
        String beforeLocale = localeFor(player);
        s.clientLocale = norm;
        if (sessions.get(player.getUUID()) != s || s.closed) {
            return;
        }
        String afterLocale = localeFor(player);
        boolean displayLocaleChanged = !beforeLocale.equals(afterLocale);
        if (!displayLocaleChanged) {
            return;
        }
        int reminderInterval = config.protocol.chatReminderIntervalSeconds;
        boolean forcedCh = forcedChatChannels(s);
        boolean persistent = forcedCh ? config.ui.chatLogin.showTitle
                : ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, reminderInterval);
        boolean reminderOn = forcedCh ? LoginModePolicy.chatReminderActive(config.ui.loginMode,
                config.ui.chatLogin.showTitle, config.ui.chatLogin.showChat, reminderInterval)
                : ClientViewPolicy.reminderEnabled(reminderInterval);
        boolean refresh = ReminderStyle.refreshTitleOnLocaleChange(displayLocaleChanged,
                s.state == AuthState.UNAUTHENTICATED, s.mode == ProtocolConstants.UI_CHAT,
                s.titleShown, persistent, reminderOn);
        if (!refresh) {
            return;
        }
        // Re-send title+subtitle+actionbar only: same authDeadline / remainingAttempts, no guide,
        // no chat reminder, no reset of attempts or countdown.
        sendPersistentTitleStart(s, player);
        LOG.debug("[UniLogin] locale {} -> {}; refreshed persistent title/subtitle/actionbar for {}",
                beforeLocale, afterLocale, s.username);
    }

    /** Returns true when the command may run; blocks non-whitelisted commands for locked players. */
    public boolean onCommandExecution(ServerPlayer player, String command) {
        if (player == null) {
            return true;
        }
        AuthSession s = sessions.get(player.getUUID());
        if (s == null || s.closed || (s.state != AuthState.UNAUTHENTICATED && s.state != AuthState.AUTHENTICATING)) {
            return true;
        }
        String raw = command == null ? "" : command.trim();
        if (raw.startsWith("/")) {
            raw = raw.substring(1);
        }
        if (raw.isEmpty()) {
            return false;
        }
        String[] parts = raw.split("\\s+", 2);
        String root = parts[0].toLowerCase(Locale.ROOT);
        String rest = parts.length > 1 ? parts[1].trim() : "";
        boolean allowed = false;
        if (root.equals("login") || root.equals(alias("login"))) {
            allowed = true;
        } else if (root.equals("register") || root.equals(alias("register"))) {
            allowed = true;
        } else if (root.equals("unilogin") || root.equals(alias("unilogin"))) {
            String sub = rest.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
            allowed = "gui".equals(sub);
        } else {
            for (String w : config.commands.preAuthWhitelist) {
                if (w.equals(root)) {
                    allowed = true;
                    break;
                }
            }
        }
        if (!allowed) {
            chat(player, "unilogin.error.command_not_allowed", Map.of());
            return false;
        }
        return true;
    }

    String alias(String root) {
        String a = config.commands.aliases.get(root);
        return a == null ? "" : a;
    }

    /** A locked player requested command suggestions: cancel and answer with an empty list. */
    public void onSuggestionRequest(ServerPlayer player, int completionId) {
        try {
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket(
                    completionId, com.mojang.brigadier.suggestion.Suggestions.empty().join()));
        } catch (Throwable t) {
            LOG.debug("[UniLogin] empty suggestion reply failed: {}", t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ command-side entry points

    AuthSession sessionOf(ServerPlayer player) {
        return player == null ? null : sessions.get(player.getUUID());
    }

    /** /login gui, /unilogin gui */
    public void cmdLoginGui(ServerPlayer player, boolean fromLogin) {
        AuthSession s = sessionOf(player);
        if (s == null) {
            return;
        }
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            chat(player, "unilogin.cmd.gui.alreadyAuthenticated", Map.of());
            return;
        }
        if (!LoginModePolicy.guiCommandAllowed(config.ui.loginMode)) {
            // LOGIN_MODE §2.3 forced CHAT: /login gui and /unilogin gui do not open the GUI or switch mode.
            chat(player, "unilogin.cmd.gui.disabled", Map.of());
            return;
        }
        if (!s.hello || !s.clientCompatible) {
            chat(player, "unilogin.cmd.gui.unavailable", Map.of());
            return;
        }
        long now = System.currentTimeMillis();
        if (config.protocol.guiReopenCooldownMs > 0 && s.lastGuiOpenAt > 0
                && now < s.lastGuiOpenAt + config.protocol.guiReopenCooldownMs) {
            chat(player, "unilogin.gui.notice.waiting", Map.of());
            return;
        }
        if (s.currentNonce == null || s.rsa == null) {
            rotateChallenge(s);
        }
        clearTitle(s, player); // task-40: /login gui clears the persistent title before opening the GUI
        s.mode = ProtocolConstants.UI_GUI;
        s.reminderActive = false;
        s.lastGuiOpenAt = now;
        sendModeState(s, ProtocolConstants.UI_GUI, true, ProtocolConstants.MODE_REASON_COMMAND);
        send(s, new Messages.OpenGui(s.currentForm, remainingAuthSeconds(s), ProtocolConstants.OPEN_REASON_COMMAND_LOGIN_GUI));
    }

    /** Chat command authentication entry (/login <pw>, /register <pw> <confirm>). Runs on main thread. */
    public void cmdSubmitPassword(ServerPlayer player, int action, String password, String confirm) {
        AuthSession s = sessionOf(player);
        if (s == null || s.closed) {
            return;
        }
        long now = System.currentTimeMillis();
        if (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT) {
            chat(player, "unilogin.error.already_authenticated", Map.of());
            return;
        }
        if (s.state == AuthState.AUTHENTICATING || s.inFlight) {
            chat(player, "unilogin.error.in_flight", Map.of());
            emitFailure(s, 12, AuthMethod.PASSWORD, 0, 0);
            return;
        }
        if (action == ProtocolConstants.ACTION_REGISTER && confirm != null && !password.equals(confirm)) {
            chat(player, "unilogin.error.confirm_mismatch", Map.of());
            emitFailure(s, 9, AuthMethod.PASSWORD, 0, 0);
            return;
        }
        long minInterval = config.protocol.minSubmitIntervalMs;
        if (minInterval > 0 && s.lastAcceptedAt > 0 && now < s.lastAcceptedAt + minInterval) {
            int retry = (int) Math.max(1, Math.min(5000, s.lastAcceptedAt + minInterval - now));
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("millis", retry);
            chat(player, "unilogin.error.rate_limited", args);
            emitFailure(s, 11, AuthMethod.PASSWORD, 0, 0);
            return;
        }
        if (s.rsa == null || s.currentNonce == null) {
            chat(player, "unilogin.error.invalid_state", Map.of());
            return;
        }
        // Shared in-flight lock with GUI submissions.
        s.inFlight = true;
        s.state = AuthState.AUTHENTICATING;
        long token = ++s.attemptToken;
        s.lastAcceptedAt = now;
        s.pendingFromCommand = true;
        s.pendingRequestId = 0;
        s.pendingAction = action;
        final String pw = password;
        try {
            authPool.execute(() -> {
                Stage1Result r1;
                try {
                    r1 = stage1Command(s, action, pw, now);
                } catch (Throwable t) {
                    LOG.error("[UniLogin] command stage1 error for {}: {}: {}", s.username, t.getClass().getName(), String.valueOf(t.getMessage()));
                    r1 = Stage1Result.error(28, action);
                }
                Stage1Result finalR1 = r1;
                server.execute(() -> afterStage1Command(s, token, finalR1));
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            s.state = AuthState.UNAUTHENTICATED;
            s.attemptToken++;
            chat(player, "unilogin.error.server_busy", Map.of());
            emitFailure(s, 13, AuthMethod.PASSWORD, 0, 0);
        }
    }

    private Stage1Result stage1Command(AuthSession s, int action, String password, long now) {
        Stage1Result r = new Stage1Result();
        r.requestId = 0;
        r.action = action;
        r.password = password;
        r.username = s.username;
        Database.AccountRecord byUuid;
        Database.AccountRecord byName;
        try {
            byUuid = s.offlineArrival ? null : db.findAccountByUuid(s.incomingUuid.toString());
            byName = db.findAccountByUsernameLower(s.usernameLower);
        } catch (Database.StorageException e) {
            r.errorCode = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
            r.rotate = true;
            r.retryAfterMs = 1000;
            return r;
        }
        Resolution res = resolve(s, byUuid, byName, now);
        r.res = res;
        boolean allowReg = config.registration.allowRegistration;
        if (action == ProtocolConstants.ACTION_LOGIN) {
            switch (res.kind) {
                case R_OFFLINE_LOGIN:
                case R_PASSWORD:
                case R_MIGRATE:
                    r.preAuthNeeded = true;
                    r.preAuthSource = res.kind == R_MIGRATE
                            ? (res.upgradePremium ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN)
                            : AuthSource.valueOf(res.account.authSource);
                    r.preAuthMethod = AuthMethod.PASSWORD;
                    r.registrationAttempt = false;
                    return r;
                case R_AUTO:
                    if (res.account != null && res.account.passwordHash != null) {
                        r.preAuthNeeded = true;
                        r.preAuthSource = AuthSource.valueOf(res.account.authSource);
                        r.preAuthMethod = AuthMethod.PASSWORD;
                        r.registrationAttempt = false;
                        return r;
                    }
                    // fall through when no password exists
                default:
                    recordNotRegisteredIpFailureOffThread(s, r, now);
                    return r;
                case R_KICK:
                    r.errorCode = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    r.terminal = true;
                    r.kickReason = ResultCode.ERR_IDENTITY_CONFLICT.code();
                    r.kickKey = res.kickKey;
                    return r;
            }
        }
        switch (res.kind) {
            case R_OFFLINE_NEW:
            case R_UNKNOWN_NEW:
                if (!allowReg) {
                    r.errorCode = ResultCode.ERR_REGISTER_DISABLED.code();
                    r.rotate = true;
                    return r;
                }
                r.preAuthNeeded = true;
                r.preAuthSource = res.kind == R_OFFLINE_NEW ? AuthSource.OFFLINE : AuthSource.UNKNOWN;
                r.preAuthMethod = AuthMethod.PASSWORD;
                r.registrationAttempt = true;
                return r;
            case R_FIRST_PASSWORD:
                if (!allowReg) {
                    r.errorCode = ResultCode.ERR_REGISTER_DISABLED.code();
                    r.rotate = true;
                    return r;
                }
                r.preAuthNeeded = true;
                r.preAuthSource = AuthSource.PREMIUM_VERIFIED;
                r.preAuthMethod = AuthMethod.PASSWORD;
                r.registrationAttempt = true;
                return r;
            default:
                r.errorCode = ResultCode.ERR_ALREADY_REGISTERED.code();
                r.rotate = true;
                return r;
        }
    }

    private void afterStage1Command(AuthSession s, long token, Stage1Result r1) {
        if (sessions.get(s.playerId) != s || s.closed || s.attemptToken != token || s.state != AuthState.AUTHENTICATING) {
            return;
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            closeSession(s, "gone");
            return;
        }
        if (r1.errorCode != 0) {
            Outcome o = new Outcome();
            o.action = r1.action;
            o.code = r1.errorCode;
            o.remainingAttempts = r1.terminal && r1.banRemainingMs > 0 ? 0 : s.remainingAttempts;
            o.rotate = r1.rotate;
            o.terminal = r1.terminal;
            o.kickReason = r1.kickReason;
            o.kickKey = r1.kickKey;
            o.retryAfterMs = Math.max(0, r1.retryAfterMs);
            o.banRemainingMs = r1.banRemainingMs;
            o.nextForm = r1.nextForm;
            o.fromCommand = true;
            o.failureEvent = isAuthFailureForEvent(o.code);
            o.failMethod = AuthMethod.PASSWORD;
            applyOutcome(s, token, o);
            return;
        }
        UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(System.currentTimeMillis(), s.playerId, s.username,
                r1.preAuthSource, r1.preAuthMethod, r1.registrationAttempt);
        ApiRuntime.dispatch(pre);
        if (pre.isCancelled()) {
            Outcome o = new Outcome();
            o.action = r1.action;
            o.code = ResultCode.ERR_PREAUTH_DENIED.code();
            o.terminal = true;
            o.kickReason = ResultCode.ERR_PREAUTH_DENIED.code();
            o.kickKey = "unilogin.kick.preauthDenied";
            o.failureEvent = true;
            o.failMethod = AuthMethod.PASSWORD;
            o.remainingAttempts = s.remainingAttempts;
            o.fromCommand = true;
            applyOutcome(s, token, o);
            return;
        }
        final Stage1Result f = r1;
        try {
            authPool.execute(() -> {
                Outcome out;
                try {
                    out = stage2(s, f);
                } catch (Throwable t) {
                    LOG.error("[UniLogin] command stage2 error for {}: {}: {}", s.username, t.getClass().getName(), String.valueOf(t.getMessage()));
                    out = new Outcome();
                    out.action = f.action;
                    out.code = 28;
                    out.rotate = true;
                    out.failureEvent = true;
                }
                out.fromCommand = true;
                if (out.code == 0 && !out.authenticated) {
                    out.commandMessageKey = "unilogin.chat.register.successLoginRequired";
                } else if (out.code == 0 && out.authenticated && f.action == ProtocolConstants.ACTION_REGISTER) {
                    out.commandMessageKey = "unilogin.chat.register.success";
                }
                Outcome finalOut = out;
                server.execute(() -> applyOutcome(s, token, finalOut));
            });
        } catch (RejectedExecutionException e) {
            Outcome o = new Outcome();
            o.action = f.action;
            o.code = ResultCode.ERR_SERVER_BUSY.code();
            o.rotate = true;
            o.retryAfterMs = 1000;
            o.fromCommand = true;
            applyOutcome(s, token, o);
        }
    }

    // ------------------------------------------------------------------ /logout, /changepassword, /unregister (player self, authenticated)

    public void cmdLogout(ServerPlayer player) {
        AuthSession s = sessionOf(player);
        if (s == null) {
            return;
        }
        if (!config.commands.logoutEnabled) {
            chat(player, "unilogin.error.command_not_allowed", Map.of());
            return;
        }
        if (s.state != AuthState.AUTHENTICATED) {
            chat(player, "unilogin.error.not_authenticated", Map.of());
            return;
        }
        final Database.AccountRecord knownAcc = s.account;
        final String username = s.username;
        final String usernameLower = s.usernameLower;
        final String playerIdStr = s.playerId.toString();
        final String incomingUuidStr = s.incomingUuid == null ? null : s.incomingUuid.toString();
        final String ip = s.ip;
        // Lock locally immediately regardless of DB outcome (never stay authenticated after /logout).
        // M-02: DB lookup and clearSession execute off the server main thread on authPool.
        if (knownAcc != null) {
            ipRevocations.revoke(knownAcc.id, knownAcc.sessionEpoch, knownAcc.sessionExpireTime,
                    System.currentTimeMillis());
        }
        relockAfterLogout(s, player, LogoutReason.COMMAND_LOGOUT);
        try {
            authPool.execute(() -> {
                boolean dbOk = true;
                try {
                    Database.AccountRecord acc = knownAcc != null ? knownAcc : db.findAccountByUsernameLower(usernameLower);
                    if (acc != null) {
                        db.clearSession(acc.id, System.currentTimeMillis());
                        ipRevocations.committed(acc.id, acc.sessionEpoch);
                    }
                } catch (Database.StorageException e) {
                    dbOk = false;
                    LOG.error("[UniLogin] /logout session revoke failed for {}: Fail-Closed (local state locked)", username);
                }
                final boolean fDbOk = dbOk;
                server.execute(() -> {
                    if (!fDbOk) {
                        ServerPlayer cur = playerOf(s);
                        if (cur != null) {
                            chat(cur, "unilogin.error.storage_unavailable", Map.of());
                        }
                    }
                    audit.log("LOGOUT", fDbOk ? "INFO" : "ERROR", username, playerIdStr, ip, "COMMAND_LOGOUT",
                            username, incomingUuidStr, fDbOk ? "SUCCESS" : "ERROR",
                            fDbOk ? null : "ERR_STORAGE_UNAVAILABLE", Map.of());
                });
            });
        } catch (RejectedExecutionException e) {
            LOG.error("[UniLogin] /logout session revoke rejected (pool saturated) for {}", username);
            chat(player, "unilogin.error.storage_unavailable", Map.of());
            audit.log("LOGOUT", "ERROR", username, playerIdStr, ip, "COMMAND_LOGOUT",
                    username, incomingUuidStr, "ERROR", "ERR_SERVER_BUSY", Map.of());
        }
    }

    /** Re-enters a fresh UNAUTHENTICATED episode in place (no inventory backup / safe spawn on /logout). */
    private void relockAfterLogout(AuthSession s, ServerPlayer player, LogoutReason reason) {
        // PROTOCOL §6.8 REAUTH: a compatible client keeps its hello/compatibility across the
        // relock and receives Challenge -> MODE_STATE(...,REAUTH) -> OPEN_GUI(...,REAUTH) (GUI
        // mode) or a fresh chat guide (CHAT mode), so /login gui and the GUI work without rejoining.
        final boolean wasCompatible = s.hello && s.clientCompatible;
        final int prevMode = s.mode;
        clearTitle(s, player); // task-40: drop any persistent reminder before the new episode starts
        s.state = AuthState.UNAUTHENTICATED;
        s.authSuccessFired = false;
        s.remainingAttempts = config.auth.maxFailuresPerConnection;
        long now = System.currentTimeMillis();
        s.authDeadline = now + config.protocol.authTimeoutSeconds * 1000L;
        s.attemptToken++;
        s.inFlight = false;
        s.ledger.clear();
        s.currentNonce = null;
        s.rsa = null; // old episode key is invalid from here; the async callback installs the fresh one
        s.hello = wasCompatible;
        s.clientCompatible = wasCompatible;
        s.graceDegraded = false;
        s.incompatible = false;
        s.reminderActive = false;
        // LOGIN_MODE §2.4: forced modes override prevMode for compatible sessions (AUTO keeps prevMode).
        s.mode = LoginModePolicy.reauthMode(config.ui.loginMode, prevMode, wasCompatible);
        s.chatReminderAt = Long.MAX_VALUE;
        s.pendingRequestId = 0;
        s.pendingFromCommand = false;
        // /logout (and self-unregister) re-locks IN PLACE: no inventoryBackup snapshot / clear and no
        // safeSpawn teleport are performed and no pending_restore row is created (RUNTIME §4.5).
        s.restoreArmed = false;
        s.restoreRow = null;
        s.restoreInventory = null;
        ProtectionManager.onRelock(s, player);
        // task-82: hide all other online players from the newly locked void player's Tab again.
        hideOtherPlayersInList(player);
        // task-97 (sync with 1.20.1-Fabric task-91): actively clear Team/Scoreboard/BossBar metadata
        // already present on the client from the authenticated phase (new locked metadata stays
        // filtered; auth resync re-adds full PlayerList + Team + Scoreboard + BossBar).
        clearScoreboardTeamBossBarForLocked(player);
        ApiRuntime.dispatch(new UniLoginLogoutEvent(now, s.playerId, s.username, reason));
        // Fresh episode needs a fresh RSA keypair; generate asynchronously, then challenge + (for a
        // compatible client) the REAUTH mode/open-gui sequence or chat guidance.
        final AuthSession sess = s;
        try {
            authPool.execute(() -> {
                try {
                    KeyPair kp = ProtocolCrypto.generateRsaKeyPair();
                    // M-02: compute form off-thread (reads DB) before hopping back to main thread.
                    final int nextForm = determineForm(sess);
                    server.execute(() -> {
                        if (sessions.get(sess.playerId) != sess || sess.closed) {
                            return;
                        }
                        sess.rsa = kp;
                        sess.currentForm = nextForm;
                        sess.graceDeadline = System.currentTimeMillis() + config.protocol.noClientGraceTicks * 50L;
                        sendChallenge(sess);
                        boolean guiMode = sess.mode != ProtocolConstants.UI_CHAT;
                        int interval = config.protocol.chatReminderIntervalSeconds;
                        if (wasCompatible && guiMode) {
                            // Compatible GUI client: reopen the login GUI directly; no chat logout line.
                            clearTitle(sess, playerOf(sess));
                            sendModeState(sess, ProtocolConstants.UI_GUI, true, ProtocolConstants.MODE_REASON_REAUTH);
                            sendOpenGui(sess, ProtocolConstants.OPEN_REASON_REAUTH);
                        } else if (reason == LogoutReason.COMMAND_LOGOUT) {
                            // task-36: exactly one short logout line (CHAT compatible -> clickable
                            // [Window login]; vanilla/no-hello -> /login usage hint). No second
                            // guide/grace line; optional configured reminders are re-armed only
                            // when chatReminderIntervalSeconds > 0 (default 0 = none).
                            ClientViewPolicy.LogoutChat kind = ClientViewPolicy.logoutChat(wasCompatible, false);
                            sendLogoutLine(sess, player, kind); // logout line is command feedback: not controlled by showChat
                            if (!wasCompatible) {
                                sess.graceDegraded = true; // suppress the delayed no-client guide
                                // task-38: vanilla/no-hello is chat-guided too, so periodic reminders
                                // (title or chat depending on chatReminderDisplay) still apply.
                                sess.mode = ProtocolConstants.UI_CHAT;
                            }
                            ServerPlayer lp = playerOf(sess);
                            if (forcedChatChannels(sess)) {
                                // LOGIN_MODE §2.4/§3.1 forced CHAT: no extra first guide after /logout (only the
                                // logout line); showChat controls whether periodic chat reminders resume, and
                                // showTitle controls the persistent title (independent of interval).
                                boolean showTitle = config.ui.chatLogin.showTitle;
                                boolean showChat = config.ui.chatLogin.showChat;
                                sess.reminderActive = LoginModePolicy.chatReminderActive(config.ui.loginMode, showTitle, showChat, interval);
                                sess.chatReminderAt = (showChat && interval > 0)
                                        ? System.currentTimeMillis() + interval * 1000L : Long.MAX_VALUE;
                                if (showTitle) {
                                    sendPersistentTitleStart(sess, lp);
                                } else {
                                    clearTitle(sess, lp);
                                }
                            } else {
                                // task-38/40 legacy (AUTO/GUI): reminders resume after logout. title display ->
                                // persistent Login title immediately; chat display -> next short chat reminder; 0 -> none.
                                sess.reminderActive = ClientViewPolicy.reminderEnabled(interval);
                                sess.nextReminderAt = System.currentTimeMillis() + Math.max(1, interval) * 1000L;
                                if (ClientViewPolicy.persistentTitleEnabled(config.protocol.chatReminderDisplay, interval)) {
                                    sendPersistentTitleStart(sess, lp);
                                } else {
                                    clearTitle(sess, lp);
                                }
                            }
                        } else if (wasCompatible) {
                            // Self-unregister / other relock on a CHAT client: one short login guide.
                            sendChatGuide(sess, false);
                        }
                        // Non-compatible non-logout relock: existing delayed no-client grace guide.
                    });
                } catch (Throwable t) {
                    server.execute(() -> {
                        if (sessions.get(sess.playerId) == sess && !sess.closed) {
                            disconnect(player, "unilogin.kick.internalError", Map.of());
                            closeSession(sess, "relock-failed");
                        }
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            disconnect(player, "unilogin.kick.internalError", Map.of());
            closeSession(s, "relock-saturated");
        }
    }

    private int determineForm(AuthSession s) {
        try {
            Database.AccountRecord byName = db.findAccountByUsernameLower(s.usernameLower);
            if (byName == null) {
                return ProtocolConstants.FORM_REGISTER;
            }
            if ("PREMIUM_VERIFIED".equals(byName.authSource) && byName.passwordHash == null
                    && "REQUIRE_ALL".equals(config.premium.policy)) {
                return ProtocolConstants.FORM_REGISTER;
            }
            return ProtocolConstants.FORM_LOGIN;
        } catch (Database.StorageException e) {
            return ProtocolConstants.FORM_LOGIN;
        }
    }

    public void cmdChangePassword(ServerPlayer player, String oldPassword, String newPassword) {
        AuthSession s = sessionOf(player);
        if (s == null) {
            return;
        }
        if (!config.commands.changepasswordEnabled) {
            chat(player, "unilogin.error.command_not_allowed", Map.of());
            return;
        }
        if (s.state != AuthState.AUTHENTICATED) {
            chat(player, "unilogin.error.not_authenticated", Map.of());
            return;
        }
        if (s.inFlight) {
            chat(player, "unilogin.error.in_flight", Map.of());
            return;
        }
        String canonical = s.account != null ? s.account.usernameCanonical : s.username;
        ResultCode policyErr = PasswordPolicy.validateNewPassword(newPassword, canonical, config.security.rules());
        if (policyErr != null) {
            chat(player, errorKeyFor(policyErr.code()), policyArgs());
            return;
        }
        s.inFlight = true;
        long token = ++s.attemptToken;
        final String oldPw = oldPassword;
        final String newPw = newPassword;
        try {
            authPool.execute(() -> {
                Outcome o = new Outcome();
                o.fromCommand = true;
                o.action = 0;
                o.requestId = 0;
                try {
                    Database.AccountRecord acc = s.account != null ? db.findAccountById(s.account.id) : db.findAccountByUsernameLower(s.usernameLower);
                    if (acc == null || acc.passwordHash == null) {
                        o.code = ResultCode.ERR_INTERNAL.code();
                        o.commandMessageKey = "unilogin.error.generic";
                    } else {
                        PasswordHasher.VerifyResult vr = PasswordHasher.verify(oldPw, acc.passwordHash);
                        if (vr.outcome() == PasswordHasher.Outcome.CORRUPT) {
                            o.code = ResultCode.ERR_INTERNAL.code();
                            o.commandMessageKey = "unilogin.error.internal_error";
                        } else if (vr.outcome() == PasswordHasher.Outcome.MISMATCH) {
                            o.code = ResultCode.ERR_INVALID_PASSWORD.code();
                            o.commandMessageKey = "unilogin.error.invalid_password";
                        } else {
                            String newHash = PasswordHasher.hash(newPw, config.security.hash.bcryptCost, random);
                            Database.ChangeResult cr = db.changePassword(acc.id, acc.passwordHash, newHash, false, System.currentTimeMillis());
                            if (cr == Database.ChangeResult.OK) {
                                o.code = 0;
                                o.authenticated = true;
                                o.apiMethod = AuthMethod.PASSWORD;
                                o.authSource = AuthSource.valueOf(acc.authSource);
                                o.commandMessageKey = "unilogin.chat.changepassword.success";
                                audit.log("PASSWORD_CHANGE", "INFO", s.username, s.playerId.toString(), s.ip, "self",
                                        s.username, acc.uuid, "SUCCESS", null, Map.of("actorSelf", true));
                            } else if (cr == Database.ChangeResult.HASH_CHANGED) {
                                o.code = ResultCode.ERR_INVALID_PASSWORD.code();
                                o.commandMessageKey = "unilogin.error.invalid_password";
                            } else {
                                o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                                o.commandMessageKey = "unilogin.error.storage_unavailable";
                            }
                        }
                    }
                } catch (Database.StorageException e) {
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                    o.commandMessageKey = "unilogin.error.storage_unavailable";
                }
                Outcome finalO = o;
                server.execute(() -> finishSelfMaintenance(s, token, finalO, true));
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            chat(player, "unilogin.error.server_busy", Map.of());
        }
    }

    private Map<String, Object> policyArgs() {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("min", config.security.password.minLength);
        args.put("max", config.security.password.maxLength);
        args.put("limit", config.registration.maxAccountsPerIp);
        args.put("millis", 1000);
        return args;
    }

    /** Applies the result of an authenticated player's self-service operation (change password / unregister). */
    private void finishSelfMaintenance(AuthSession s, long token, Outcome o, boolean keepAuthenticated) {
        if (sessions.get(s.playerId) != s || s.closed || s.attemptToken != token) {
            return;
        }
        ServerPlayer player = playerOf(s);
        if (player == null) {
            return;
        }
        s.inFlight = false;
        if (o.code == 0) {
            chat(player, o.commandMessageKey == null ? "unilogin.chat.changepassword.success" : o.commandMessageKey, Map.of());
            if (!keepAuthenticated) {
                // self unregister: account deleted; re-lock immediately
                s.account = null;
                relockAfterLogout(s, player, LogoutReason.SELF_UNREGISTER);
            }
        } else {
            chat(player, o.commandMessageKey == null ? errorKeyFor(o.code) : o.commandMessageKey, policyArgs());
        }
    }

    public void cmdUnregister(ServerPlayer player, String password) {
        AuthSession s = sessionOf(player);
        if (s == null) {
            return;
        }
        if (!config.commands.unregisterEnabled) {
            chat(player, "unilogin.error.command_not_allowed", Map.of());
            return;
        }
        if (s.state != AuthState.AUTHENTICATED) {
            chat(player, "unilogin.error.not_authenticated", Map.of());
            return;
        }
        if (s.account == null) {
            chat(player, "unilogin.error.internal_error", Map.of());
            return;
        }
        if (s.inFlight) {
            chat(player, "unilogin.error.in_flight", Map.of());
            return;
        }
        s.inFlight = true;
        long token = ++s.attemptToken;
        final long accountId = s.account.id;
        final String pw = password;
        try {
            authPool.execute(() -> {
                Outcome o = new Outcome();
                o.fromCommand = true;
                try {
                    Database.AccountRecord acc = db.findAccountById(accountId);
                    if (acc == null || acc.passwordHash == null) {
                        o.code = ResultCode.ERR_INTERNAL.code();
                    } else {
                        PasswordHasher.VerifyResult vr = PasswordHasher.verify(pw, acc.passwordHash);
                        if (vr.outcome() == PasswordHasher.Outcome.OK) {
                            boolean deleted = db.deleteAccount(accountId);
                            if (deleted) {
                                o.code = 0;
                                o.commandMessageKey = "unilogin.chat.unregister.success";
                                audit.log("ADMIN_CMD", "INFO", s.username, s.playerId.toString(), s.ip, "self_unregister",
                                        s.username, acc.uuid, "SUCCESS", null, Map.of("self", true));
                                audit.log("LOGOUT", "INFO", s.username, s.playerId.toString(), s.ip, "SELF_UNREGISTER",
                                        s.username, acc.uuid, "SUCCESS", null, Map.of());
                            } else {
                                o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                            }
                        } else if (vr.outcome() == PasswordHasher.Outcome.MISMATCH) {
                            o.code = ResultCode.ERR_INVALID_PASSWORD.code();
                            o.commandMessageKey = "unilogin.error.invalid_password";
                        } else {
                            o.code = ResultCode.ERR_INTERNAL.code();
                            o.commandMessageKey = "unilogin.error.internal_error";
                        }
                    }
                } catch (Database.StorageException e) {
                    o.code = ResultCode.ERR_STORAGE_UNAVAILABLE.code();
                    o.commandMessageKey = "unilogin.error.storage_unavailable";
                }
                Outcome finalO = o;
                server.execute(() -> finishSelfMaintenance(s, token, finalO, false));
            });
        } catch (RejectedExecutionException e) {
            s.inFlight = false;
            chat(player, "unilogin.error.server_busy", Map.of());
        }
    }

    // ------------------------------------------------------------------ admin helper: reload

    public UniLoginConfig.LoadResult doReload() {
        Path cfgFile = gameDir.resolve("config/unilogin/config.json");
        UniLoginConfig.LoadResult lr = UniLoginConfig.load(cfgFile, config, true);
        if (lr.fatal) {
            LOG.error("[UniLogin] reload failed: {}", lr.error);
            return lr;
        }
        config = lr.config;
        Log4jCommandFilter.installOrUpdate(config.commands);
        i18n.reload(config, gameDir, s -> LOG.warn("[UniLogin] {}", s), s -> LOG.error("[UniLogin] {}", s));
        audit.reload(config.audit, gameDir);
        onReminderConfigChanged(); // task-40: switch/clear persistent title or chat schedule immediately
        warnIsolationConfig(); // task-43: reload affects new / relocked episodes; existing sessions keep current isolation until then
        return lr;
    }

    // ------------------------------------------------------------------ API backend

    private final class Backend implements ApiRuntime.ApiBackend {
        private AuthSession session(UUID id) {
            return id == null ? null : sessions.get(id);
        }

        @Override
        public boolean isAuthenticated(UUID playerId) {
            AuthSession s = session(playerId);
            return s != null && !s.closed && (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT);
        }

        @Override
        public boolean isAuthenticatedByName(String username) {
            String lower = username.toLowerCase(Locale.ROOT);
            for (AuthSession s : sessions.values()) {
                if (!s.closed && s.usernameLower.equals(lower)
                        && (s.state == AuthState.AUTHENTICATED || s.state == AuthState.EXEMPT)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean isRegistered(String username) {
            if (Thread.currentThread() == server.getRunningThread() || "Server thread".equals(Thread.currentThread().getName())) {
                throw new IllegalStateException("isRegistered must not be called on the server main thread; use isRegisteredAsync");
            }
            String lower = normalizeApiUsername(username);
            if (lower == null) {
                return false;
            }
            try {
                return db.isUsernameRegistered(lower);
            } catch (Database.StorageException e) {
                throw new UniLoginApiException("storage query failed", e);
            }
        }

        @Override
        public java.util.concurrent.CompletableFuture<Boolean> isRegisteredAsync(String username) {
            String lower = normalizeApiUsername(username);
            if (lower == null) {
                return java.util.concurrent.CompletableFuture.completedFuture(false);
            }
            java.util.concurrent.CompletableFuture<Boolean> future = new java.util.concurrent.CompletableFuture<>();
            try {
                authPool.execute(() -> {
                    try {
                        future.complete(db.isUsernameRegistered(lower));
                    } catch (Database.StorageException e) {
                        future.completeExceptionally(new UniLoginApiException("storage query failed", e));
                    } catch (Throwable t) {
                        future.completeExceptionally(new UniLoginApiException("storage query failed", t));
                    }
                });
            } catch (RejectedExecutionException e) {
                future.completeExceptionally(new UniLoginApiException("auth pool saturated"));
            }
            return future;
        }

        @Override
        public AuthSource getAuthSource(UUID playerId) {
            AuthSession s = session(playerId);
            if (s == null || s.account == null) {
                return AuthSource.UNKNOWN;
            }
            try {
                return AuthSource.valueOf(s.account.authSource);
            } catch (RuntimeException e) {
                return AuthSource.UNKNOWN;
            }
        }

        @Override
        public AuthState getAuthState(UUID playerId) {
            AuthSession s = session(playerId);
            if (s == null || s.closed) {
                return AuthState.UNAUTHENTICATED;
            }
            return s.state;
        }

        @Override
        public UUID getPlayerUuid(String username) {
            if (username == null || username.isEmpty()) {
                return null;
            }
            String lower = username.toLowerCase(Locale.ROOT);
            if (lower.length() > 32) {
                return null;
            }
            for (int i = 0; i < username.length(); i++) {
                char c = username.charAt(i);
                if (c < 0x20 || c == 0x7F) {
                    return null;
                }
            }
            for (AuthSession s : sessions.values()) {
                if (!s.closed && s.usernameLower.equals(lower) && s.state != AuthState.UNAUTHENTICATED) {
                    return s.playerId;
                }
            }
            for (AuthSession s : sessions.values()) {
                if (!s.closed && s.usernameLower.equals(lower)) {
                    return s.playerId;
                }
            }
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String normalizeApiUsername(String username) {
        if (username == null) {
            throw new NullPointerException("username");
        }
        if (username.isEmpty() || username.length() > 64) {
            return null;
        }
        for (int i = 0; i < username.length(); i++) {
            char c = username.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return null;
            }
        }
        String lower = username.toLowerCase(Locale.ROOT);
        if (lower.isEmpty() || lower.length() > 32) {
            return null;
        }
        return lower;
    }
}
