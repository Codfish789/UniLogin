package io.github.codfish789.unilogin.core.isolation;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchStartPacket;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundCooldownPacket;
import net.minecraft.network.protocol.game.ClientboundCustomChatCompletionsPacket;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundDeleteChatPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundHorseScreenOpenPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundMerchantOffersPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRecipePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundSelectAdvancementsTabPacket;
import net.minecraft.network.protocol.game.ClientboundServerDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.network.protocol.game.ClientboundSetSimulationDistancePacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.network.protocol.configuration.ClientboundUpdateEnabledFeaturesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.Set;

/**
 * Runtime pre-void outbound filter (NeoForge 20.2 / MC 1.20.2 / Mojmap).
 *
 * <p>Between the player's connection being created and the server moving the locked player into
 * {@code unilogin:void}, every outbound game-package packet is dropped unless it is in the
 * deliberate login/auth/UI allow-list below. This is the broad, deny-by-default counterpart of the
 * Fabric task-76 {@code LockedPacketFilter}: chunk/light/block/entity/particle/sound/map/world-border
 * /position/respawn packets can never reach the client before void entry (no overworld chunk or
 * entity/position leak), while login, custom payload, keep-alive, chat, title/subtitle/actionbar,
 * inventory, recipe and command-tree packets still work. Once {@code isolationVoidActive} is set
 * (before the void teleport packets are sent) the filter is off, so void chunks/position arrive
 * normally. Common-package packets (keep-alive/ping/custom payload if any) pass untouched.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static final String GAME_PACKAGE_PREFIX = "net.minecraft.network.protocol.game.";

    private static final Set<Class<?>> PRE_VOID_ALLOW = Set.of(
            ClientboundLoginPacket.class, ClientboundCustomPayloadPacket.class,
            ClientboundKeepAlivePacket.class, ClientboundPingPacket.class,
            ClientboundCommandsPacket.class, ClientboundCommandSuggestionsPacket.class,
            ClientboundSystemChatPacket.class, ClientboundPlayerChatPacket.class,
            ClientboundDisguisedChatPacket.class, ClientboundDeleteChatPacket.class,
            ClientboundCustomChatCompletionsPacket.class, ClientboundSetTitleTextPacket.class,
            ClientboundSetSubtitleTextPacket.class, ClientboundSetTitlesAnimationPacket.class,
            ClientboundClearTitlesPacket.class, ClientboundSetActionBarTextPacket.class,
            ClientboundPlayerAbilitiesPacket.class, ClientboundGameEventPacket.class,
            ClientboundChangeDifficultyPacket.class, ClientboundSetCarriedItemPacket.class,
            ClientboundSetHealthPacket.class, ClientboundSetExperiencePacket.class,
            ClientboundContainerClosePacket.class, ClientboundContainerSetContentPacket.class,
            ClientboundContainerSetDataPacket.class, ClientboundContainerSetSlotPacket.class,
            ClientboundOpenScreenPacket.class, ClientboundHorseScreenOpenPacket.class,
            ClientboundMerchantOffersPacket.class, ClientboundCooldownPacket.class,
            ClientboundPlayerInfoUpdatePacket.class, ClientboundPlayerInfoRemovePacket.class,
            ClientboundUpdateRecipesPacket.class, ClientboundUpdateTagsPacket.class,
            ClientboundRecipePacket.class, ClientboundUpdateEnabledFeaturesPacket.class,
            ClientboundSelectAdvancementsTabPacket.class, ClientboundUpdateAdvancementsPacket.class,
            ClientboundSetTimePacket.class, ClientboundBossEventPacket.class,
            ClientboundServerDataPacket.class,
            ClientboundSetSimulationDistancePacket.class, ClientboundSetChunkCacheRadiusPacket.class,
            ClientboundAwardStatsPacket.class, ClientboundDisconnectPacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetScorePacket.class, ClientboundSetPlayerTeamPacket.class,
            ClientboundTabListPacket.class, ClientboundUpdateMobEffectPacket.class,
            ClientboundRemoveMobEffectPacket.class, ClientboundBlockChangedAckPacket.class,
            // 1.20.2+ chunk batching: the flow-control start/finish frames carry no world data and
            // MUST pass so the client acknowledges the (otherwise dropped) pre-void batch and the
            // sender's quota (unacknowledgedBatches/max=1) never deadlocks; the actual chunk
            // packets between them are still dropped until the void respawn.
            ClientboundChunkBatchStartPacket.class, ClientboundChunkBatchFinishedPacket.class);

    /** true when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        if (packet == null) {
            return false;
        }
        Class<?> type = packet.getClass();
        if (!type.getName().startsWith(GAME_PACKAGE_PREFIX)) {
            return false;
        }
        return !PRE_VOID_ALLOW.contains(type);
    }

    /** exposed for diagnostics/tests (number of explicitly allowed game-package packet classes). */
    public static int preVoidAllowClassCount() {
        return PRE_VOID_ALLOW.size();
    }

    // ------------------------------------------------------------------ task-82/94: locked-info filter

    /**
     * Other-player information channels dropped for the entire locked void episode (pre-void join
     * window + in void, until authentication): boss bars, other players' chat / chat suggestions /
     * death messages, tab header/footer, scoreboard objectives/scores/display slots and teams.
     * PlayerList / PlayerRemove packets are rewritten entry-by-entry to SELF only in the server
     * Mixin; vanilla join/leave system messages are suppressed by
     * {@link #isOtherPlayerJoinLeaveMessage(Packet)}.
     */
    private static final Set<Class<?>> LOCKED_INFO_DROP = Set.of(
            ClientboundBossEventPacket.class, ClientboundPlayerChatPacket.class,
            ClientboundDisguisedChatPacket.class, ClientboundCustomChatCompletionsPacket.class,
            ClientboundPlayerCombatKillPacket.class, ClientboundTabListPacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetScorePacket.class, ClientboundSetPlayerTeamPacket.class);

    /** task-82/94: true when this other-player metadata packet must be dropped for a locked void player. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return packet != null && LOCKED_INFO_DROP.contains(packet.getClass());
    }

    /**
     * task-82: suppress vanilla "X joined the game" / "X left the game" system messages while
     * locked so other players' names don't leak through chat. UniLogin's own system messages
     * (guide, errors, registration/login confirmations) are not translatable join/leave keys and
     * are kept.
     */
    public static boolean isOtherPlayerJoinLeaveMessage(Packet<?> packet) {
        try {
            if (!(packet instanceof ClientboundSystemChatPacket chat) || chat.content() == null) {
                return false;
            }
            if (!(chat.content().getContents() instanceof TranslatableContents tc)) {
                return false;
            }
            String key = tc.getKey();
            return "multiplayer.player.joined".equals(key)
                    || "multiplayer.player.left".equals(key)
                    || "multiplayer.player.joined.renamed".equals(key);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
