package io.github.codfish789.unilogin.core.isolation;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAwardStatsPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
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
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Runtime pre-void and locked-info outbound filter (NeoForge 20.6 / MC 1.20.6 / Mojmap).
 *
 * <p>H-06: recursively unrolls {@link ClientboundBundlePacket}.</p>
 * <p>H-01: {@link ClientboundPlayerChatPacket} is NOT dropped at low-level send; locked signed
 * chat is intercepted at {@code ServerGamePacketListenerImpl.sendPlayerChatMessage} HEAD before
 * pending signature chain mutation.</p>
 */
public final class LockedPacketFilter {
    private static final int MAX_BUNDLE_DEPTH = 8;

    private LockedPacketFilter() {
    }

    /** Outcome of filtering a single outbound packet. */
    public static final class FilterOutcome {
        public static final FilterOutcome ALLOW = new FilterOutcome(Action.ALLOW, null);
        public static final FilterOutcome DROP = new FilterOutcome(Action.DROP, null);

        public enum Action { ALLOW, DROP, REPLACE }

        public final Action action;
        public final Packet<?> replacement;

        private FilterOutcome(Action action, Packet<?> replacement) {
            this.action = action;
            this.replacement = replacement;
        }

        public static FilterOutcome replace(Packet<?> packet) {
            return new FilterOutcome(Action.REPLACE, packet);
        }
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
            ClientboundChunkBatchStartPacket.class, ClientboundChunkBatchFinishedPacket.class);

    /** true when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        // NeoForge pairs each chunk with its auxiliary light payload. Keeping that payload by
        // itself can produce an empty bundle when the receiver has no matching mod channel.
        if (packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket custom
                && custom.payload() instanceof net.neoforged.neoforge.network.payload.AuxiliaryLightDataPayload) {
            return true;
        }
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
     * Other-player information channels dropped for the entire locked void episode.
     * H-01: ClientboundPlayerChatPacket is intentionally excluded here and intercepted earlier at
     * ServerGamePacketListenerImpl.sendPlayerChatMessage HEAD before pending signature mutation.
     */
    private static final Set<Class<?>> LOCKED_INFO_DROP = Set.of(
            ClientboundBossEventPacket.class,
            ClientboundDisguisedChatPacket.class, ClientboundCustomChatCompletionsPacket.class,
            ClientboundPlayerCombatKillPacket.class, ClientboundTabListPacket.class,
            ClientboundSetDisplayObjectivePacket.class, ClientboundSetObjectivePacket.class,
            ClientboundSetScorePacket.class, ClientboundSetPlayerTeamPacket.class);

    /** task-82/94: true when this other-player metadata packet must be dropped for a locked void player. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return packet != null && LOCKED_INFO_DROP.contains(packet.getClass());
    }

    /** suppress vanilla "X joined the game" / "X left the game" system messages while locked. */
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

    /** H-06: filters an outbound packet including recursive unrolling of {@link ClientboundBundlePacket}. */
    public static FilterOutcome filterOutbound(Packet<?> packet, ServerPlayer player,
                                               boolean filterLockedInfo, boolean filterPreVoid) {
        return filterOutboundDepth(packet, player, filterLockedInfo, filterPreVoid, 0);
    }

    @SuppressWarnings("unchecked")
    private static FilterOutcome filterOutboundDepth(Packet<?> packet, ServerPlayer player,
                                                     boolean filterLockedInfo, boolean filterPreVoid,
                                                     int depth) {
        if (packet == null || (!filterLockedInfo && !filterPreVoid)) {
            return FilterOutcome.ALLOW;
        }
        if (packet instanceof ClientboundBundlePacket bundle) {
            if (depth >= MAX_BUNDLE_DEPTH) {
                return FilterOutcome.DROP;
            }
            List<Packet<? super ClientGamePacketListener>> kept = new ArrayList<>();
            boolean modified = false;
            for (Packet<? super ClientGamePacketListener> sub : bundle.subPackets()) {
                FilterOutcome subOut = filterOutboundDepth(sub, player, filterLockedInfo, filterPreVoid, depth + 1);
                if (subOut.action == FilterOutcome.Action.ALLOW) {
                    kept.add(sub);
                } else if (subOut.action == FilterOutcome.Action.REPLACE && subOut.replacement != null) {
                    kept.add((Packet<? super ClientGamePacketListener>) subOut.replacement);
                    modified = true;
                } else {
                    modified = true;
                }
            }
            if (!modified) {
                return FilterOutcome.ALLOW;
            }
            if (kept.isEmpty()) {
                return FilterOutcome.DROP;
            }
            return FilterOutcome.replace(new ClientboundBundlePacket(kept));
        }
        if (filterLockedInfo) {
            if (packet instanceof ClientboundPlayerInfoUpdatePacket pl) {
                UUID self = player.getUUID();
                boolean hasSelf = false;
                boolean hasOther = false;
                for (ClientboundPlayerInfoUpdatePacket.Entry e : pl.entries()) {
                    if (self.equals(e.profileId())) {
                        hasSelf = true;
                    } else {
                        hasOther = true;
                    }
                }
                if (hasOther) {
                    if (hasSelf) {
                        return FilterOutcome.replace(new ClientboundPlayerInfoUpdatePacket(
                                EnumSet.copyOf(pl.actions()), List.of(player)));
                    }
                    return FilterOutcome.DROP;
                }
                return FilterOutcome.ALLOW;
            }
            if (packet instanceof ClientboundPlayerInfoRemovePacket pr) {
                UUID self = player.getUUID();
                List<UUID> keep = new ArrayList<>();
                for (UUID u : pr.profileIds()) {
                    if (self.equals(u)) {
                        keep.add(u);
                    }
                }
                if (keep.size() != pr.profileIds().size()) {
                    return keep.isEmpty()
                            ? FilterOutcome.DROP
                            : FilterOutcome.replace(new ClientboundPlayerInfoRemovePacket(keep));
                }
                return FilterOutcome.ALLOW;
            }
            if (isOtherPlayerJoinLeaveMessage(packet) || shouldDropLockedInfo(packet)) {
                return FilterOutcome.DROP;
            }
        }
        if (filterPreVoid && shouldDropPreVoid(packet)) {
            return FilterOutcome.DROP;
        }
        return FilterOutcome.ALLOW;
    }

    /** Record only definitions that pass the outbound filters. */
    public static void recordMetadata(Object listener, Packet<?> packet) {
        if (packet instanceof ClientboundSetPlayerTeamPacket team) {
            var action = team.getTeamAction();
            if (action != null) {
                io.github.codfish789.unilogin.core.MetadataView.team(listener, team.getName(), action == ClientboundSetPlayerTeamPacket.Action.ADD);
            }
        } else if (packet instanceof ClientboundSetObjectivePacket objective) {
            int method = objective.getMethod();
            if (method == ClientboundSetObjectivePacket.METHOD_ADD || method == ClientboundSetObjectivePacket.METHOD_REMOVE) {
                io.github.codfish789.unilogin.core.MetadataView.objective(listener, objective.getObjectiveName(), method == ClientboundSetObjectivePacket.METHOD_ADD);
            }
        } else if (packet instanceof ClientboundBundlePacket bundle) {
            for (var element : bundle.subPackets()) {
                recordMetadata(listener, element);
            }
        }
    }
}
