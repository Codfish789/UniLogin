package io.github.codfish789.unilogin.forge;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;

import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAddExperienceOrbPacket;
import net.minecraft.network.protocol.game.ClientboundAddMobPacket;
import net.minecraft.network.protocol.game.ClientboundAddPaintingPacket;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundAddVibrationSignalPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockBreakAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundChatPacket;
import net.minecraft.network.protocol.game.ClientboundCustomSoundPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatEndPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatEnterPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderLerpSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderSizePacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDelayPacket;
import net.minecraft.network.protocol.game.ClientboundSetBorderWarningDistancePacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityLinkPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ClientboundTagQueryPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

/**
 * 1.17.1 runtime mirror of {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy}.
 *
 * <p><b>P1-2 pre-void outbound filter:</b> {@link #shouldDropPreVoid(Packet)} matches outbound
 * world-data / entity / position / block / particle / sound / map / world-border packets using
 * class literals (runtime packet classes are remapped official names, so simple-name strings
 * cannot be used). It is only consulted while the player is in the pre-void join window, and
 * deliberately does NOT match login/respawn/custom payload/keep-alive/chat/title/subtitle/actionbar/
 * inventory/recipes/command-tree packets needed to log in and enter the void.</p>
 *
 * <p><b>P0-1 player-info / Tab privacy:</b> {@link #isPlayerInfo(Packet)} lets the send hook strip
 * player-info packets down to the locked player's own entry; {@link #PlayerInfoSupport} holds the
 * self-identification helpers.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static final List<Class<?>> PRE_VOID_DROP = Arrays.asList(
            ClientboundAddEntityPacket.class, ClientboundAddExperienceOrbPacket.class,
            ClientboundAddMobPacket.class, ClientboundAddPaintingPacket.class,
            ClientboundAddPlayerPacket.class, ClientboundAddVibrationSignalPacket.class,
            ClientboundAnimatePacket.class, ClientboundBlockBreakAckPacket.class,
            ClientboundBlockDestructionPacket.class, ClientboundBlockEntityDataPacket.class,
            ClientboundBlockEventPacket.class, ClientboundBlockUpdatePacket.class,
            ClientboundCustomSoundPacket.class, ClientboundEntityEventPacket.class,
            ClientboundExplodePacket.class, ClientboundForgetLevelChunkPacket.class,
            ClientboundInitializeBorderPacket.class, ClientboundLevelChunkPacket.class,
            ClientboundLevelEventPacket.class, ClientboundLevelParticlesPacket.class,
            ClientboundLightUpdatePacket.class, ClientboundMapItemDataPacket.class,
            ClientboundMoveEntityPacket.class, ClientboundPingPacket.class,
            ClientboundPlayerCombatEndPacket.class, ClientboundPlayerCombatEnterPacket.class,
            ClientboundPlayerCombatKillPacket.class, ClientboundPlayerLookAtPacket.class,
            ClientboundPlayerPositionPacket.class, ClientboundRemoveEntitiesPacket.class,
            ClientboundRemoveMobEffectPacket.class, ClientboundRotateHeadPacket.class,
            ClientboundSectionBlocksUpdatePacket.class, ClientboundSetBorderCenterPacket.class,
            ClientboundSetBorderLerpSizePacket.class, ClientboundSetBorderSizePacket.class,
            ClientboundSetBorderWarningDelayPacket.class, ClientboundSetBorderWarningDistancePacket.class,
            ClientboundSetCameraPacket.class, ClientboundSetChunkCacheCenterPacket.class,
            ClientboundSetChunkCacheRadiusPacket.class, ClientboundSetDefaultSpawnPositionPacket.class,
            ClientboundSetEntityDataPacket.class, ClientboundSetEntityLinkPacket.class,
            ClientboundSetEntityMotionPacket.class, ClientboundSetEquipmentPacket.class,
            ClientboundSetPassengersPacket.class, ClientboundSetTimePacket.class,
            ClientboundSoundEntityPacket.class, ClientboundSoundPacket.class,
            ClientboundStopSoundPacket.class, ClientboundTagQueryPacket.class,
            ClientboundTeleportEntityPacket.class, ClientboundUpdateAttributesPacket.class,
            ClientboundUpdateMobEffectPacket.class,
            // task-96: Team / Scoreboard / BossBar metadata must never reach a pre-void player.
            ClientboundSetPlayerTeamPacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetScorePacket.class,
            ClientboundBossEventPacket.class);

    /**
     * task-96: metadata packets already on the client from an authenticated phase are actively
     * cleared on /logout relock, and any NEW packet of these classes is dropped for the whole
     * locked void episode (initial lock included). The deliberate clear packets bypass the filter
     * via {@code ForgeLoginGuard.META_BYPASS}.
     */
    private static final List<Class<?>> LOCKED_INFO_DROP = Arrays.asList(
            ClientboundSetPlayerTeamPacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetScorePacket.class,
            ClientboundBossEventPacket.class,
            // task-104: Tab header/footer and the death-screen (combat kill) packet.
            ClientboundTabListPacket.class, ClientboundPlayerCombatKillPacket.class);

    /** True when this outbound packet must be dropped during the pre-void join window (P1-2). */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        for (Class<?> c : PRE_VOID_DROP) {
            if (c.isInstance(packet)) {
                return true;
            }
        }
        return false;
    }

    /** True for the vanilla player-info / Tab packet (handled by the self-only strip logic). */
    public static boolean isPlayerInfo(Packet<?> packet) {
        return packet instanceof ClientboundPlayerInfoPacket;
    }

    /** task-96: true when new Team/Scoreboard/BossBar metadata must be dropped for a locked player. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        for (Class<?> c : LOCKED_INFO_DROP) {
            if (c.isInstance(packet)) {
                return true;
            }
        }
        return false;
    }

    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    /**
     * task-104: selective filter for 1.17.1's single {@code ClientboundChatPacket} (there is no
     * separate system-chat packet; {@code ChatType} carries CHAT / SYSTEM / GAME_INFO):
     * <ul>
     *   <li>{@code CHAT} with a non-zero sender UUID = another player's chat (or /me) → drop;
     *       {@code CHAT} with the zero UUID = server/UniLogin feedback → keep;</li>
     *   <li>{@code SYSTEM}: vanilla join/leave broadcasts (translatable
     *       {@code multiplayer.player.joined / left / joined.renamed}) and death messages
     *       (translatable keys starting with {@code death.}) → drop; every other SYSTEM message
     *       (UniLogin guide / errors / green confirmations / logout line, command feedback) → keep;</li>
     *   <li>{@code GAME_INFO} (actionbar-class messages) → keep.</li>
     * </ul>
     * UniLogin's own chat is sent via {@code ServerPlayer.sendMessage(Component, Util.NIL_UUID)}
     * which is {@code ClientboundChatPacket(SYSTEM, zeroUUID)} and literal text → always kept.
     */
    public static boolean shouldDropLockedChat(Packet<?> packet) {
        if (!(packet instanceof ClientboundChatPacket)) {
            return false;
        }
        try {
            ClientboundChatPacket chat = (ClientboundChatPacket) packet;
            ChatType type = chat.getType();
            if (type == ChatType.CHAT) {
                UUID sender = chat.getSender();
                return sender != null && !ZERO_UUID.equals(sender);
            }
            if (type == ChatType.SYSTEM) {
                return isJoinLeaveOrDeathMessage(chat.getMessage());
            }
            return false;
        } catch (Throwable t) {
            // best-effort classification: never drop if uncertain
            return false;
        }
    }

    /** task-104: vanilla 1.17.1 join/leave and death broadcasts are translatable system chat. */
    private static boolean isJoinLeaveOrDeathMessage(Component message) {
        if (message instanceof TranslatableComponent) {
            String key = ((TranslatableComponent) message).getKey();
            return IsolationSecurityPolicy.isJoinLeaveMessageKey(key)
                    || IsolationSecurityPolicy.isDeathMessageKey(key);
        }
        return false;
    }

    /**
     * P0-1 C2S deny-by-default for locked players: ONLY the minimal allow-list reaches vanilla
     * handlers. Everything else (spectator teleport, creative inventory, container clicks, NBT
     * queries, command-block/structure updates, abilities, recipe/book/sign/etc.) is dropped at
     * the network read choke point before any handler runs.
     */
    public static boolean shouldDropLockedC2S(Packet<?> packet) {
        if (packet == null) {
            return true;
        }
        return !(packet instanceof ServerboundCustomPayloadPacket
                || packet instanceof ServerboundClientInformationPacket
                || packet instanceof ServerboundKeepAlivePacket
                || packet instanceof ServerboundAcceptTeleportationPacket
                || packet instanceof ServerboundChatPacket
                || packet instanceof ServerboundCommandSuggestionPacket
                || packet instanceof ServerboundMovePlayerPacket
                || packet instanceof ServerboundPlayerActionPacket
                || packet instanceof ServerboundUseItemOnPacket
                || packet instanceof ServerboundUseItemPacket
                || packet instanceof ServerboundInteractPacket);
    }

    public static int preVoidDropClassCount() {
        return PRE_VOID_DROP.size();
    }
}
