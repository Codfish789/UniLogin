package io.github.codfish789.unilogin.core.isolation;

import java.util.Set;

/**
 * Pure security policy tables for locked (unauthenticated) players, NeoForge 20.2 / MC 1.20.2
 * (Mojmap names; the actual runtime enforcement lives in {@code ServerGamePacketListenerImplMixin}
 * and is validated against these sets by the reflection/static wiring tests).
 *
 * <p><b>C2S deny-by-default:</b> a locked player may only reach the small set of handlers needed
 * for authentication / chat commands / connection liveness, plus handlers with their own stricter
 * guard. Everything else is cancelled at HEAD by {@code ServerGamePacketListenerImplMixin}. In
 * particular the vanilla spectator-teleport packet ({@code ServerboundTeleportToEntityPacket})
 * must never reach vanilla {@code handleTeleportToEntityPacket}, which would teleport a void
 * spectator to an authenticated player and stream overworld chunks/entities to them (P0).</p>
 *
 * <p><b>Pre-void S2C filter:</b> until the player has entered {@code unilogin:void}, outbound
 * world-data / entity / position / block / particle / sound / map / world-border packets are
 * dropped; login, respawn (void entry happens after the filter is off), custom payload, keep-alive,
 * chat, title/subtitle/actionbar, inventory, recipe/command-tree and locale packets are allowed.
 * The runtime {@code LockedPacketFilter} implements a broad "drop every game-package Clientbound
 * packet that is not explicitly allow-listed" rule; this pure table documents/asserts the classes
 * that are explicitly allowed and representative classes that must be dropped.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** C2S packets denied for locked players (position-changing move packets are handled specially). */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "ServerboundSeenAdvancementsPacket",
            "ServerboundPaddleBoatPacket",
            "ServerboundEditBookPacket",
            "ServerboundContainerButtonClickPacket",
            "ServerboundContainerClickPacket",
            "ServerboundPlayerCommandPacket",
            "ServerboundClientCommandPacket",
            "ServerboundContainerClosePacket",
            "ServerboundPlaceRecipePacket",
            "ServerboundSetCreativeModeSlotPacket",
            "ServerboundSwingPacket",
            "ServerboundJigsawGeneratePacket",
            "ServerboundChatAckPacket",
            "ServerboundPickItemPacket",
            "ServerboundPlayerActionPacket",
            "ServerboundPlayerInputPacket",
            "ServerboundUseItemOnPacket",
            "ServerboundInteractPacket",
            "ServerboundUseItemPacket",
            "ServerboundMovePlayerPacket",
            "ServerboundChatSessionUpdatePacket",
            "ServerboundBlockEntityTagQuery",
            "ServerboundEntityTagQuery",
            "ServerboundRecipeBookSeenRecipePacket",
            "ServerboundRecipeBookChangeSettingsPacket",
            "ServerboundRenameItemPacket",
            "ServerboundSelectTradePacket",
            "ServerboundTeleportToEntityPacket",
            "ServerboundSetBeaconPacket",
            "ServerboundSetCommandBlockPacket",
            "ServerboundSetCommandMinecartPacket",
            "ServerboundChangeDifficultyPacket",
            "ServerboundLockDifficultyPacket",
            "ServerboundSetJigsawBlockPacket",
            "ServerboundPlayerAbilitiesPacket",
            "ServerboundSetCarriedItemPacket",
            "ServerboundSignUpdatePacket",
            "ServerboundSetStructureBlockPacket",
            "ServerboundMoveVehiclePacket",
            // 1.20.2 additions absent from the 1.20.1 reference set:
            // ServerboundConfigurationAcknowledgedPacket (configuration re-enter request) and
            // ServerboundPingRequestPacket (configuration/status ping). 1.20.2 has no
            // ServerboundContainerSlotStateChangedPacket (added in 1.20.3), so the deny list
            // has 41 entries on this branch.
            "ServerboundConfigurationAcknowledgedPacket",
            "ServerboundPingRequestPacket");

    /**
     * The minimal C2S allow-list for locked players (everything not listed here or in the special
     * guarded handlers is treated as denied). Kept in parity with the runtime Mixin.
     * ChunkBatchReceived is a harmless flow-control acknowledgement required for 1.20.2+ chunk
     * batching (void chunks); Tab/ClientSettings/Chat/ChatCommand/CustomPayload have their own
     * stricter guards; KeepAlive and AcceptTeleportation are connection liveness.
     */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "ServerboundAcceptTeleportationPacket",
            "ServerboundChatPacket",
            "ServerboundChatCommandPacket",
            "ServerboundClientInformationPacket",
            "ServerboundCustomPayloadPacket",
            "ServerboundKeepAlivePacket",
            "ServerboundCommandSuggestionPacket",
            "ServerboundChunkBatchReceivedPacket");

    /** Game-package S2C packets that may pass during the pre-void join window. */
    public static final Set<String> PRE_VOID_S2C_ALLOW = Set.of(
            "ClientboundLoginPacket", "ClientboundCustomPayloadPacket", "ClientboundKeepAlivePacket",
            "ClientboundPingPacket", "ClientboundCommandsPacket", "ClientboundCommandSuggestionsPacket",
            "ClientboundSystemChatPacket", "ClientboundPlayerChatPacket", "ClientboundDisguisedChatPacket",
            "ClientboundDeleteChatPacket", "ClientboundCustomChatCompletionsPacket",
            "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
            "ClientboundSetTitlesAnimationPacket", "ClientboundClearTitlesPacket",
            "ClientboundSetActionBarTextPacket", "ClientboundPlayerAbilitiesPacket",
            "ClientboundGameEventPacket", "ClientboundChangeDifficultyPacket",
            "ClientboundSetCarriedItemPacket", "ClientboundSetHealthPacket",
            "ClientboundSetExperiencePacket", "ClientboundContainerClosePacket",
            "ClientboundContainerSetContentPacket", "ClientboundContainerSetDataPacket",
            "ClientboundContainerSetSlotPacket", "ClientboundOpenScreenPacket",
            "ClientboundHorseScreenOpenPacket", "ClientboundMerchantOffersPacket",
            "ClientboundCooldownPacket", "ClientboundPlayerInfoUpdatePacket",
            "ClientboundPlayerInfoRemovePacket", "ClientboundUpdateRecipesPacket",
            "ClientboundUpdateTagsPacket", "ClientboundRecipePacket",
            "ClientboundUpdateEnabledFeaturesPacket", "ClientboundSelectAdvancementsTabPacket",
            "ClientboundUpdateAdvancementsPacket", "ClientboundSetTimePacket",
            "ClientboundBossEventPacket", "ClientboundServerDataPacket",
            "ClientboundResourcePackPacket", "ClientboundSetSimulationDistancePacket",
            "ClientboundSetChunkCacheRadiusPacket", "ClientboundAwardStatsPacket",
            "ClientboundDisconnectPacket", "ClientboundSetDisplayObjectivePacket",
            "ClientboundSetObjectivePacket", "ClientboundSetScorePacket",
            "ClientboundSetPlayerTeamPacket", "ClientboundTabListPacket",
            "ClientboundUpdateMobEffectPacket", "ClientboundRemoveMobEffectPacket",
            "ClientboundBlockChangedAckPacket", "ClientboundChunkBatchStartPacket",
            "ClientboundChunkBatchFinishedPacket");

    /** Representative game-package S2C packets that MUST be dropped during the pre-void window. */
    public static final Set<String> PRE_VOID_S2C_DROP_SAMPLES = Set.of(
            "ClientboundLevelChunkWithLightPacket", "ClientboundChunksBiomesPacket",
            "ClientboundLightUpdatePacket", "ClientboundForgetLevelChunkPacket",
            "ClientboundBlockUpdatePacket", "ClientboundSectionBlocksUpdatePacket",
            "ClientboundBlockEntityDataPacket", "ClientboundBlockEventPacket",
            "ClientboundBlockDestructionPacket", "ClientboundAddEntityPacket",
            "ClientboundAddExperienceOrbPacket", "ClientboundRemoveEntitiesPacket",
            "ClientboundSetEntityDataPacket", "ClientboundSetEquipmentPacket",
            "ClientboundSetPassengersPacket", "ClientboundSetEntityLinkPacket",
            "ClientboundSetEntityMotionPacket", "ClientboundMoveEntityPacket",
            "ClientboundTeleportEntityPacket", "ClientboundRotateHeadPacket",
            "ClientboundUpdateAttributesPacket", "ClientboundPlayerLookAtPacket",
            "ClientboundLevelEventPacket", "ClientboundLevelParticlesPacket",
            "ClientboundExplodePacket", "ClientboundSoundPacket",
            "ClientboundSoundEntityPacket", "ClientboundStopSoundPacket",
            "ClientboundMapItemDataPacket", "ClientboundOpenSignEditorPacket",
            "ClientboundSetCameraPacket", "ClientboundPlayerPositionPacket",
            "ClientboundRespawnPacket", "ClientboundSetDefaultSpawnPositionPacket",
            "ClientboundSetChunkCacheCenterPacket", "ClientboundSetBorderCenterPacket",
            "ClientboundSetBorderSizePacket", "ClientboundInitializeBorderPacket",
            "ClientboundMoveVehiclePacket", "ClientboundBundlePacket",
            "ClientboundPlayerCombatKillPacket", "ClientboundHurtAnimationPacket");

    public static boolean isLockedC2SDenied(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_DENY.contains(packetSimpleName);
    }

    public static boolean isLockedC2SAllowed(String packetSimpleName) {
        return packetSimpleName != null && LOCKED_C2S_ALLOW.contains(packetSimpleName);
    }

    public static boolean isPreVoidS2CAllowed(String packetSimpleName) {
        return packetSimpleName != null && PRE_VOID_S2C_ALLOW.contains(packetSimpleName);
    }

    public static boolean isPreVoidS2CDrop(String packetSimpleName) {
        return packetSimpleName != null && PRE_VOID_S2C_DROP_SAMPLES.contains(packetSimpleName);
    }
}
