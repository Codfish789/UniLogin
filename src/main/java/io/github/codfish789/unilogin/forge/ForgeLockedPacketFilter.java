package io.github.codfish789.unilogin.forge;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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
import net.minecraft.network.protocol.game.ClientboundCustomSoundPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundOpenSignEditorPacket;
import net.minecraft.network.protocol.game.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatEndPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatEnterPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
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
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket;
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
 * 1.18.2 runtime mirror of {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy}
 * (retrofit of task-76/78/82/93/96/104). Class-literal filters only: runtime packet classes are
 * remapped official names, so name strings are never used for {@code instanceof}.
 *
 * <ul>
 *   <li><b>PRE_VOID_DROP</b>: world-data / entity / position / block / particle / sound / map /
 *       border / team / scoreboard / boss-bar packets dropped while a locked player is still in
 *       the pre-void join window (or returning from void). Login, Respawn, CustomPayload,
 *       KeepAlive, chat, title/subtitle/actionbar, inventory, recipes and command tree packets
 *       deliberately pass so logging in and entering void works.</li>
 *   <li><b>LOCKED_INFO_DROP</b>: metadata hidden for the whole locked void episode; the deliberate
 *       clear packets sent under {@code listSyncBypass} pass (ForgeIsolationGuard.shouldFilterLockedInfo
 *       checks the bypass), new updates stay filtered.</li>
 *   <li><b>C2S allowlist</b>: deny-by-default for locked players at the Connection read choke point
 *       (ConnectionMixin); only the minimal auth/interaction handlers reach vanilla. Movement,
 *       block actions and interaction are allowed through to the per-handler freeze/deny + ghost
 *       resync logic; everything else (spectator teleport, containers, creative slots, NBT/tag
 *       queries, signs/books/recipes/advancements, command blocks/structure/jigsaw, abilities,
 *       vehicle/paddle/input, pick/swap, resource-pack, command suggestions gate...) is dropped.</li>
 * </ul>
 *
 * <p>1.18.2 specifics vs 1.20.1: chunks are ClientboundLevelChunkWithLightPacket (no
 * ClientboundLevelChunkPacket); there is no Bundle/Biome/ChunkBiome/HurtAnimation/DamageEvent packet;
 * AddMob/AddPainting/AddVibrationSignal/CustomSound/CombatEnd/CombatEnter still exist; chat is the
 * single ClientboundChatPacket (ChatType CHAT/SYSTEM/GAME_INFO).</p>
 */
public final class ForgeLockedPacketFilter {
    private ForgeLockedPacketFilter() {
    }

    /** Pre-void world/entity/position/meta packet classes (52 classes; mirrors 1.17.1 + 1.20.1 set). */
    private static final List<Class<?>> PRE_VOID_DROP = Collections.unmodifiableList(Arrays.asList(
            ClientboundAddEntityPacket.class, ClientboundAddExperienceOrbPacket.class,
            ClientboundAddMobPacket.class, ClientboundAddPaintingPacket.class,
            ClientboundAddPlayerPacket.class, ClientboundAddVibrationSignalPacket.class,
            ClientboundAnimatePacket.class, ClientboundBlockBreakAckPacket.class,
            ClientboundBlockDestructionPacket.class, ClientboundBlockEntityDataPacket.class,
            ClientboundBlockEventPacket.class, ClientboundBlockUpdatePacket.class,
            ClientboundCustomSoundPacket.class, ClientboundEntityEventPacket.class,
            ClientboundExplodePacket.class, ClientboundForgetLevelChunkPacket.class,
            ClientboundInitializeBorderPacket.class, ClientboundLevelChunkWithLightPacket.class,
            ClientboundLevelEventPacket.class, ClientboundLevelParticlesPacket.class,
            ClientboundLightUpdatePacket.class, ClientboundMapItemDataPacket.class,
            ClientboundMoveEntityPacket.class, ClientboundMoveVehiclePacket.class,
            ClientboundOpenSignEditorPacket.class, ClientboundPingPacket.class,
            ClientboundPlayerCombatEndPacket.class,
            ClientboundPlayerCombatEnterPacket.class, ClientboundPlayerCombatKillPacket.class,
            ClientboundPlayerLookAtPacket.class, ClientboundPlayerPositionPacket.class,
            ClientboundRemoveEntitiesPacket.class, ClientboundRemoveMobEffectPacket.class,
            ClientboundRotateHeadPacket.class, ClientboundSectionBlocksUpdatePacket.class,
            ClientboundSetBorderCenterPacket.class, ClientboundSetBorderLerpSizePacket.class,
            ClientboundSetBorderSizePacket.class, ClientboundSetBorderWarningDelayPacket.class,
            ClientboundSetBorderWarningDistancePacket.class, ClientboundSetCameraPacket.class,
            ClientboundSetChunkCacheCenterPacket.class, ClientboundSetChunkCacheRadiusPacket.class,
            ClientboundSetDefaultSpawnPositionPacket.class, ClientboundSetEntityDataPacket.class,
            ClientboundSetEntityLinkPacket.class, ClientboundSetEntityMotionPacket.class,
            ClientboundSetEquipmentPacket.class, ClientboundSetPassengersPacket.class,
            ClientboundSetSimulationDistancePacket.class, ClientboundSetTimePacket.class,
            ClientboundSoundEntityPacket.class, ClientboundSoundPacket.class,
            ClientboundStopSoundPacket.class, ClientboundTagQueryPacket.class,
            ClientboundTeleportEntityPacket.class, ClientboundUpdateAttributesPacket.class,
            ClientboundUpdateMobEffectPacket.class,
            // task-96: Team / Scoreboard / BossBar metadata must never reach a pre-void player.
            ClientboundSetPlayerTeamPacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetScorePacket.class,
            ClientboundBossEventPacket.class));

    /** Whole-episode locked metadata drop (cleared/restored explicitly by ForgeBridge). */
    private static final List<Class<?>> LOCKED_INFO_DROP = Collections.unmodifiableList(Arrays.asList(
            ClientboundSetPlayerTeamPacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetScorePacket.class,
            ClientboundBossEventPacket.class,
            ClientboundTabListPacket.class, ClientboundPlayerCombatKillPacket.class));

    /** C2S allowlist for locked players (deny-by-default at Connection.channelRead0). */
    private static final List<Class<?>> LOCKED_C2S_ALLOW = Collections.unmodifiableList(Arrays.asList(
            ServerboundCustomPayloadPacket.class,
            ServerboundClientInformationPacket.class,
            ServerboundKeepAlivePacket.class,
            ServerboundAcceptTeleportationPacket.class,
            ServerboundChatPacket.class,
            ServerboundCommandSuggestionPacket.class,
            ServerboundMovePlayerPacket.class,
            ServerboundPlayerActionPacket.class,
            ServerboundUseItemOnPacket.class,
            ServerboundUseItemPacket.class,
            ServerboundInteractPacket.class));

    /** True when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDrop(Packet<?> packet) {
        return matches(PRE_VOID_DROP, packet);
    }

    /** Compatibility alias used by the ForgeIsolationGuard / tests. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        return shouldDrop(packet);
    }

    /** True when new Team/Scoreboard/BossBar/Tab/death metadata must be dropped while locked. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return matches(LOCKED_INFO_DROP, packet);
    }

    /** P0-1 deny-by-default: true when this inbound play packet must not reach vanilla for a locked player. */
    public static boolean shouldDropLockedC2S(Packet<?> packet) {
        if (packet == null) {
            return true;
        }
        for (Class<?> c : LOCKED_C2S_ALLOW) {
            if (c.isInstance(packet)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matches(List<Class<?>> classes, Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        for (Class<?> c : classes) {
            if (c.isInstance(packet)) {
                return true;
            }
        }
        return false;
    }

    // ---- introspection for reflection tests (real 1.18.2 packet classes) ----

    public static List<Class<?>> preVoidDropClasses() {
        return PRE_VOID_DROP;
    }

    public static List<Class<?>> lockedInfoDropClasses() {
        return LOCKED_INFO_DROP;
    }

    public static List<Class<?>> lockedC2SAllowClasses() {
        return LOCKED_C2S_ALLOW;
    }

    public static int preVoidDropClassCount() {
        return PRE_VOID_DROP.size();
    }

    public static int lockedInfoDropClassCount() {
        return LOCKED_INFO_DROP.size();
    }

    public static int lockedC2SAllowClassCount() {
        return LOCKED_C2S_ALLOW.size();
    }

    /** task-212: true for team/scoreboard/display/bossbar packets (never buffered for replay). */
    public static boolean isLockedMetadataPacket(net.minecraft.network.protocol.Packet<?> packet) {
        return packet != null
                && io.github.codfish789.unilogin.core.isolation.MetadataRestorePolicy.isLockedMetadataPacket(
                        packet.getClass().getSimpleName());
    }
}
