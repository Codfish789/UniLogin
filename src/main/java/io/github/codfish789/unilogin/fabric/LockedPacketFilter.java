package io.github.codfish789.unilogin.fabric;

import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockValueDebugS2CPacket;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.ChatSuggestionsS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkBiomeDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkRenderDistanceCenterS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkValueDebugS2CPacket;
import net.minecraft.network.packet.s2c.play.DamageTiltS2CPacket;
import net.minecraft.network.packet.s2c.play.DeathMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.DebugSampleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAttachS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAttributesS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityEquipmentUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPassengersSetS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionSyncS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySetHeadYawS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusEffectS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityValueDebugS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EventDebugS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.GameTestHighlightPosS2CPacket;
import net.minecraft.network.packet.s2c.play.ItemPickupAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.LookAtS2CPacket;
import net.minecraft.network.packet.s2c.play.MapUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.MoveMinecartAlongTrackS2CPacket;
import net.minecraft.network.packet.s2c.play.NbtQueryResponseS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundFromEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRemoveS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.ProfilelessChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.ProjectilePowerS2CPacket;
import net.minecraft.network.packet.s2c.play.RemoveEntityStatusEffectS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardScoreResetS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardScoreUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.SetCameraEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.SignEditorOpenS2CPacket;
import net.minecraft.network.packet.s2c.play.StopSoundS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import net.minecraft.network.packet.s2c.play.VehicleMoveS2CPacket;
import net.minecraft.network.packet.s2c.play.WaypointS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderCenterChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderInitializeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderInterpolateSizeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderSizeChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderWarningBlocksChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderWarningTimeChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * task-76 P1-2 runtime filter: suppresses world-data / entity / position / block / particle /
 * sound / map / world-border S2C packets while a locked player is still in the pre-void join
 * window. Mirrors {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy#PRE_VOID_S2C_DROP}
 * using {@code instanceof}/{@code Class} literals (production packets are remapped, so simple-name
 * strings cannot be used at runtime).
 *
 * <p>Deliberately NOT in this set: GameJoin / PlayerRespawn / CustomPayload / KeepAlive / chat /
 * title / subtitle / title fade / clear title / overlay actionbar / player list / command tree /
 * recipes / inventory / abilities / game state / metadata / health / experience / screen packets.
 * Those are needed to log in and enter the void, and the void teleport + void chunks are sent only
 * after {@code isolationVoidActive=true} (filter off), so void world data is delivered normally.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static final Set<Class<?>> PRE_VOID_DROP = Set.of(
            BlockBreakingProgressS2CPacket.class, BlockEntityUpdateS2CPacket.class,
            BlockEventS2CPacket.class, BlockUpdateS2CPacket.class, BundleS2CPacket.class,
            BlockValueDebugS2CPacket.class, ChunkValueDebugS2CPacket.class,
            ChunkBiomeDataS2CPacket.class, ChunkDataS2CPacket.class, ChunkDeltaUpdateS2CPacket.class,
            ChunkRenderDistanceCenterS2CPacket.class, DamageTiltS2CPacket.class,
            DebugSampleS2CPacket.class,
            EntitiesDestroyS2CPacket.class, EntityAnimationS2CPacket.class,
            EntityAttachS2CPacket.class, EntityAttributesS2CPacket.class, EntityDamageS2CPacket.class,
            EntityEquipmentUpdateS2CPacket.class, EntityPassengersSetS2CPacket.class,
            EntityPositionS2CPacket.class, EntityPositionSyncS2CPacket.class, EntityS2CPacket.class,
            EntitySetHeadYawS2CPacket.class, EntityValueDebugS2CPacket.class,
            EntitySpawnS2CPacket.class, EntityStatusEffectS2CPacket.class, EntityStatusS2CPacket.class,
            EntityTrackerUpdateS2CPacket.class, EntityVelocityUpdateS2CPacket.class,
            EventDebugS2CPacket.class, ExplosionS2CPacket.class, GameTestHighlightPosS2CPacket.class,
            ItemPickupAnimationS2CPacket.class, LightUpdateS2CPacket.class, LookAtS2CPacket.class,
            MapUpdateS2CPacket.class, NbtQueryResponseS2CPacket.class, ParticleS2CPacket.class,
            PlaySoundFromEntityS2CPacket.class, PlaySoundS2CPacket.class,
            PlayerPositionLookS2CPacket.class, PlayerSpawnPositionS2CPacket.class,
            ProjectilePowerS2CPacket.class, MoveMinecartAlongTrackS2CPacket.class,
            RemoveEntityStatusEffectS2CPacket.class,
            SetCameraEntityS2CPacket.class, SignEditorOpenS2CPacket.class, StopSoundS2CPacket.class,
            UnloadChunkS2CPacket.class, VehicleMoveS2CPacket.class, WaypointS2CPacket.class,
            WorldBorderCenterChangedS2CPacket.class, WorldBorderInitializeS2CPacket.class,
            WorldBorderInterpolateSizeS2CPacket.class, WorldBorderSizeChangedS2CPacket.class,
            WorldBorderWarningBlocksChangedS2CPacket.class,
            WorldBorderWarningTimeChangedS2CPacket.class, WorldEventS2CPacket.class,
            WorldTimeUpdateS2CPacket.class);

    /**
     * task-82: other-player information channels that must be dropped for the entire locked void
     * episode (pre-void + in void, until authentication): boss bars, other players' chat / chat
     * suggestions, death messages, tab header/footer, scoreboard / teams. Player list and player
     * remove packets are filtered entry-by-entry to self in ServerPlayNetworkHandlerMixin; join/leave
     * system messages are suppressed by {@link #isOtherPlayerJoinLeaveMessage(GameMessageS2CPacket)}.
     */
    private static final Set<Class<?>> LOCKED_INFO_DROP = Set.of(
            BossBarS2CPacket.class, ChatSuggestionsS2CPacket.class,
            DeathMessageS2CPacket.class, PlayerListHeaderS2CPacket.class,
            ProfilelessChatMessageS2CPacket.class, ScoreboardDisplayS2CPacket.class,
            ScoreboardObjectiveUpdateS2CPacket.class, ScoreboardScoreResetS2CPacket.class, ScoreboardScoreUpdateS2CPacket.class,
            TeamS2CPacket.class, WaypointS2CPacket.class);

    /** true when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        return packet != null && PRE_VOID_DROP.contains(packet.getClass());
    }

    private static final int MAX_BUNDLE_DEPTH = 8;

    /** Without a viewer, packets requiring a per-player rewrite cannot be sent intact. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return filterLockedInfo(packet, null, 0) != packet;
    }

    /** Returns the original packet, a self-only replacement, or null to suppress delivery. */
    public static Packet<?> filterLockedInfo(Packet<?> packet, ServerPlayerEntity player) {
        return filterLockedInfo(packet, player, 0);
    }

    @SuppressWarnings("unchecked") // Every replacement below is a server-to-client play packet.
    private static Packet<?> filterLockedInfo(Packet<?> packet, ServerPlayerEntity player, int depth) {
        if (packet == null || LOCKED_INFO_DROP.contains(packet.getClass())) {
            return null;
        }
        if (packet instanceof BundleS2CPacket bundle) {
            if (depth >= MAX_BUNDLE_DEPTH) {
                return null;
            }
            return BundleContents.filter(bundle, bundle.getPackets(),
                    child -> (Packet<? super ClientPlayPacketListener>) filterLockedInfo(child, player, depth + 1),
                    BundleS2CPacket::new);
        }
        if (packet instanceof PlayerListS2CPacket info) {
            if (player == null) {
                return null;
            }
            UUID self = player.getUuid();
            boolean hasSelf = false;
            boolean hasOther = false;
            for (PlayerListS2CPacket.Entry entry : info.getEntries()) {
                if (self.equals(entry.profileId())) {
                    hasSelf = true;
                } else {
                    hasOther = true;
                }
            }
            if (hasOther) {
                return hasSelf ? new PlayerListS2CPacket(info.getActions(), List.of(player)) : null;
            }
        }
        if (packet instanceof PlayerRemoveS2CPacket remove) {
            if (player == null) {
                return null;
            }
            UUID self = player.getUuid();
            if (remove.profileIds().stream().anyMatch(id -> !self.equals(id))) {
                return remove.profileIds().contains(self) ? new PlayerRemoveS2CPacket(List.of(self)) : null;
            }
        }
        if (packet instanceof GameMessageS2CPacket message && isOtherPlayerJoinLeaveMessage(message)) {
            return null;
        }
        return packet;
    }

    static final class BundleContents {
        private BundleContents() {}

        static <T, B> B filter(B original, Iterable<T> children, UnaryOperator<T> filter, Function<List<T>, B> pack) {
            List<T> kept = new ArrayList<>();
            boolean changed = false;
            for (T child : children) {
                T result = filter.apply(child);
                if (result != null) {
                    kept.add(result);
                }
                changed |= result == null || result != child;
            }
            if (!changed) {
                return original;
            }
            return kept.isEmpty() ? null : pack.apply(kept);
        }
    }

    /**
     * task-82: suppress vanilla "X joined the game" / "X left the game" system messages while locked
     * so other players' names don't leak through chat. UniLogin's own system messages (guide, errors,
     * registration/login confirmations, which may be unprefixed error strings such as "Incorrect
     * password.") are not translatable join/leave keys and are kept.
     */
    public static boolean isOtherPlayerJoinLeaveMessage(GameMessageS2CPacket packet) {
        try {
            if (packet == null) {
                return false;
            }
            Text content = packet.content();
            if (content == null || !(content.getContent() instanceof TranslatableTextContent ttc)) {
                return false;
            }
            String key = ttc.getKey();
            return "multiplayer.player.joined".equals(key)
                    || "multiplayer.player.left".equals(key)
                    || "multiplayer.player.joined.renamed".equals(key);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** exposed for diagnostics/tests (number of dropped packet classes). */
    public static int preVoidDropClassCount() {
        return PRE_VOID_DROP.size();
    }

    /** exposed for diagnostics/tests (number of other-player info packet classes). */
    public static int lockedInfoDropClassCount() {
        return LOCKED_INFO_DROP.size();
    }
}
