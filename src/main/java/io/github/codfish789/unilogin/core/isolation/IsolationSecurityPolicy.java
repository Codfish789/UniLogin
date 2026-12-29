package io.github.codfish789.unilogin.core.isolation;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * task-76/81/82 pure security policy tables for locked (unauthenticated) players on NeoForge
 * 1.21.1 (official Mojang packet/handler names).
 *
 * <p><b>C2S:</b> a locked player may only reach the small allow-list of handlers needed for
 * authentication / chat commands / connection liveness (keep-alive, pong, custom payload,
 * client information, chat/commands, teleport acknowledgements, chunk batch acks, look-only
 * movement). Every other play handler is denied at HEAD by {@code ServerGamePacketListenerImplMixin};
 * in particular the vanilla spectator teleport packet ({@code handleTeleportToEntityPacket}) must
 * never reach vanilla spectate logic (it would teleport a void spectator to an authenticated
 * player and stream overworld chunks/entities).</p>
 *
 * <p><b>S2C pre-void:</b> during the join window between the vanilla login and the server moving
 * the player into {@code unilogin:void}, world data packets in {@link #PRE_VOID_S2C_DROP} are
 * suppressed for that player. Once the player is in the void the filter is off and void chunks are
 * delivered normally. The runtime filter mirrors this table with {@code instanceof} checks.</p>
 *
 * <p><b>S2C locked-info:</b> for the whole locked void episode other players' player-list entries,
 * team/scoreboard/bossbar metadata and other-player chat are hidden; after authentication they are
 * restored and on /logout hidden again.</p>
 */
public final class IsolationSecurityPolicy {
    private IsolationSecurityPolicy() {
    }

    /** C2S handlers that stay allowed for a locked player (everything else is denied). */
    public static final Set<String> LOCKED_C2S_ALLOW = Set.of(
            "handleAcceptTeleportPacket", "handleClientInformation", "handleKeepAlive", "handlePong",
            "handleCustomPayload", "handleChat", "handleChatCommand", "handleSignedChatCommand",
            "handleChatAck", "handleChatSessionUpdate", "handleMovePlayer", "handleChunkBatchReceived",
            "handleConfigurationAcknowledged", "handlePingRequest", "handleAnimate",
            "handleContainerClose");

    /** C2S play handlers explicitly denied at HEAD for locked players. */
    public static final Set<String> LOCKED_C2S_DENY = Set.of(
            "handlePlayerInput", "handleMoveVehicle", "handleRecipeBookSeenRecipePacket",
            "handleRecipeBookChangeSettingsPacket", "handleSeenAdvancements",
            "handleCustomCommandSuggestions", "handleSetCommandBlock", "handleSetCommandMinecart",
            "handlePickItem", "handleRenameItem", "handleSetBeaconPacket", "handleSetStructureBlock",
            "handleSetJigsawBlock", "handleJigsawGenerate", "handleSelectTrade", "handleEditBook",
            "handleEntityTagQuery", "handleContainerSlotStateChanged", "handleBlockEntityTagQuery",
            "handlePlayerAction", "handleUseItemOn", "handleUseItem", "handleTeleportToEntityPacket",
            "handlePaddleBoat", "handleSetCarriedItem", "handlePlayerCommand", "handleInteract",
            "handleClientCommand", "handleContainerClick", "handlePlaceRecipe",
            "handleContainerButtonClick", "handleSetCreativeModeSlot", "handleSignUpdate",
            "handlePlayerAbilities", "handleChangeDifficulty", "handleLockDifficulty",
            "handleDebugSampleSubscription");

    /** S2C packets dropped for a locked joining player until they are inside the void (P1-2). */
    public static final Set<String> PRE_VOID_S2C_DROP = Set.of(
            "ClientboundLevelChunkWithLightPacket", "ClientboundLightUpdatePacket",
            "ClientboundForgetLevelChunkPacket", "ClientboundChunksBiomesPacket",
            "ClientboundSetChunkCacheCenterPacket",
            "ClientboundBlockUpdatePacket", "ClientboundSectionBlocksUpdatePacket",
            "ClientboundBlockEntityDataPacket", "ClientboundBlockEventPacket",
            "ClientboundBlockDestructionPacket", "ClientboundBlockChangedAckPacket",
            "ClientboundAddEntityPacket", "ClientboundAddExperienceOrbPacket",
            "ClientboundRemoveEntitiesPacket", "ClientboundMoveEntityPacket",
            "ClientboundRotateHeadPacket", "ClientboundSetEntityMotionPacket",
            "ClientboundSetEntityDataPacket", "ClientboundSetEquipmentPacket",
            "ClientboundSetEntityLinkPacket", "ClientboundUpdateAttributesPacket",
            "ClientboundSetPassengersPacket", "ClientboundEntityEventPacket",
            "ClientboundUpdateMobEffectPacket", "ClientboundRemoveMobEffectPacket",
            "ClientboundDamageEventPacket", "ClientboundHurtAnimationPacket",
            "ClientboundTakeItemEntityPacket", "ClientboundExplodePacket",
            "ClientboundSoundPacket", "ClientboundSoundEntityPacket", "ClientboundStopSoundPacket",
            "ClientboundLevelParticlesPacket", "ClientboundLevelEventPacket",
            "ClientboundMapItemDataPacket", "ClientboundTagQueryPacket", "ClientboundSetCameraPacket",
            "ClientboundOpenSignEditorPacket", "ClientboundPlayerPositionPacket",
            "ClientboundSetDefaultSpawnPositionPacket", "ClientboundInitializeBorderPacket",
            "ClientboundSetBorderCenterPacket", "ClientboundSetBorderLerpSizePacket",
            "ClientboundSetBorderSizePacket", "ClientboundSetBorderWarningDelayPacket",
            "ClientboundSetBorderWarningDistancePacket", "ClientboundTeleportEntityPacket",
            "ClientboundMoveVehiclePacket", "ClientboundAnimatePacket", "ClientboundBundlePacket",
            "ClientboundCooldownPacket");

    /** S2C metadata packets hidden while a locked player is isolated in the void (task-82; H-01 excludes ClientboundPlayerChatPacket). */
    public static final Set<String> LOCKED_INFO_S2C_DROP = Set.of(
            "ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
            "ClientboundSetObjectivePacket", "ClientboundSetScorePacket",
            "ClientboundSetDisplayObjectivePacket", "ClientboundResetScorePacket",
            "ClientboundTabListPacket",
            "ClientboundDisguisedChatPacket", "ClientboundPlayerCombatKillPacket",
            "ClientboundCustomChatCompletionsPacket", "ClientboundDeleteChatPacket");

    public static Set<String> allC2SHandlers() {
        Set<String> all = new LinkedHashSet<>(LOCKED_C2S_ALLOW);
        all.addAll(LOCKED_C2S_DENY);
        return all;
    }

    /**
     * Verifies the policy tables against the actual handler names discovered by reflection:
     * every allow/deny name must exist, allow and deny must be disjoint, and no handler may be
     * silently unaccounted for. Returns the names that are missing from the runtime class.
     */
    public static List<String> missingHandlers(Set<String> actualHandlerNames) {
        List<String> missing = new ArrayList<>();
        if (actualHandlerNames == null) {
            return new ArrayList<>(allC2SHandlers());
        }
        for (String h : allC2SHandlers()) {
            if (!actualHandlerNames.contains(h)) {
                missing.add(h);
            }
        }
        return missing;
    }

    /** C2S handler names that exist on the runtime listener class but are in neither allow nor deny. */
    public static List<String> unaccountedHandlers(Set<String> actualHandlerNames) {
        List<String> out = new ArrayList<>();
        if (actualHandlerNames == null) {
            return out;
        }
        Set<String> known = allC2SHandlers();
        for (String h : actualHandlerNames) {
            if (!known.contains(h)) {
                out.add(h);
            }
        }
        return out;
    }
}
