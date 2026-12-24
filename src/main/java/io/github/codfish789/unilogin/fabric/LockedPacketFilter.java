package io.github.codfish789.unilogin.fabric;

import net.minecraft.network.Packet;
import net.minecraft.network.MessageType;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkLoadDistanceS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkRenderDistanceCenterS2CPacket;
import net.minecraft.network.packet.s2c.play.DeathMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAttachS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityAttributesS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityEquipmentUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPassengersSetS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySetHeadYawS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusEffectS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.ExperienceOrbSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ItemPickupAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.LookAtS2CPacket;
import net.minecraft.network.packet.s2c.play.MapUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.MobSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.NbtQueryResponseS2CPacket;
import net.minecraft.network.packet.s2c.play.PaintingSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayPingS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundFromEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundIdS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.RemoveEntityStatusEffectS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardPlayerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.SetCameraEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.SignEditorOpenS2CPacket;
import net.minecraft.network.packet.s2c.play.StopSoundS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import net.minecraft.network.packet.s2c.play.VehicleMoveS2CPacket;
import net.minecraft.network.packet.s2c.play.VibrationS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderCenterChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderInitializeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderInterpolateSizeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderSizeChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderWarningBlocksChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderWarningTimeChangedS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableText;

import java.util.Set;
import java.util.UUID;

/**
 * task-80 P1-2 runtime filter (1.17.1): suppresses world-data / entity / position / block /
 * particle / sound / map / world-border S2C packets while a locked player is still in the
 * pre-void join window. Mirrors
 * {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy#PRE_VOID_S2C_DROP}
 * using {@code Class} literals (production packet names are remapped, so simple-name strings
 * cannot be used at runtime).
 *
 * <p>Deliberately NOT in this set: {@code GameJoinS2CPacket}, {@code PlayerRespawnS2CPacket},
 * {@code CustomPayloadS2CPacket}, {@code KeepAliveS2CPacket}, chat / title / subtitle / title fade
 * / clear title / overlay actionbar / player list / command tree / command suggestions / recipes
 * / inventory / abilities / game state / health / experience / time / scoreboard packets. Those
 * are needed to log in and enter the void, and the void teleport + void chunks are sent only
 * after {@code isolationVoidActive=true} (filter off), so void world data is delivered normally.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static final Set<Class<?>> PRE_VOID_DROP = Set.of(
            BlockBreakingProgressS2CPacket.class, BlockEntityUpdateS2CPacket.class,
            BlockEventS2CPacket.class, BlockUpdateS2CPacket.class,
            ChunkDataS2CPacket.class, ChunkDeltaUpdateS2CPacket.class,
            ChunkLoadDistanceS2CPacket.class, ChunkRenderDistanceCenterS2CPacket.class,
            DeathMessageS2CPacket.class, EntitiesDestroyS2CPacket.class,
            EntityAnimationS2CPacket.class, EntityAttachS2CPacket.class,
            EntityAttributesS2CPacket.class, EntityEquipmentUpdateS2CPacket.class,
            EntityPassengersSetS2CPacket.class, EntityPositionS2CPacket.class,
            EntityS2CPacket.class, EntitySetHeadYawS2CPacket.class, EntitySpawnS2CPacket.class,
            EntityStatusEffectS2CPacket.class, EntityStatusS2CPacket.class,
            EntityTrackerUpdateS2CPacket.class, EntityVelocityUpdateS2CPacket.class,
            ExplosionS2CPacket.class, ExperienceOrbSpawnS2CPacket.class,
            ItemPickupAnimationS2CPacket.class, LightUpdateS2CPacket.class, LookAtS2CPacket.class,
            MapUpdateS2CPacket.class, MobSpawnS2CPacket.class, NbtQueryResponseS2CPacket.class,
            PaintingSpawnS2CPacket.class, ParticleS2CPacket.class, PlayPingS2CPacket.class,
            PlaySoundFromEntityS2CPacket.class, PlaySoundIdS2CPacket.class,
            PlaySoundS2CPacket.class, PlayerPositionLookS2CPacket.class,
            PlayerSpawnPositionS2CPacket.class, PlayerSpawnS2CPacket.class,
            RemoveEntityStatusEffectS2CPacket.class, SetCameraEntityS2CPacket.class,
            SignEditorOpenS2CPacket.class, StopSoundS2CPacket.class, UnloadChunkS2CPacket.class,
            VehicleMoveS2CPacket.class, VibrationS2CPacket.class,
            WorldBorderCenterChangedS2CPacket.class, WorldBorderInitializeS2CPacket.class,
            WorldBorderInterpolateSizeS2CPacket.class, WorldBorderSizeChangedS2CPacket.class,
            WorldBorderWarningBlocksChangedS2CPacket.class,
            WorldBorderWarningTimeChangedS2CPacket.class, WorldEventS2CPacket.class);

    /** true when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        return packet != null && PRE_VOID_DROP.contains(packet.getClass());
    }

    /** exposed for diagnostics/tests (number of dropped packet classes; must match the policy table). */
    public static int preVoidDropClassCount() {
        return PRE_VOID_DROP.size();
    }

    /** exposed for tests: simple names of the runtime drop classes. */
    public static Set<String> preVoidDropSimpleNames() {
        Set<String> out = new java.util.HashSet<>();
        for (Class<?> c : PRE_VOID_DROP) {
            out.add(c.getSimpleName());
        }
        return out;
    }

    // ------------------------------------------------------------------ task-95 locked-info filter

    private static final UUID ZERO_UUID = new UUID(0L, 0L);

    /**
     * Other-player information channels dropped for the entire locked void episode (pre-void join
     * window and in void, until authentication). Mirrors
     * {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy#LOCKED_INFO_S2C_DROP}.
     * Player list / removal packets are rewritten entry-by-entry to the player's self in the mixin;
     * {@code GameMessageS2CPacket} is filtered selectively by
     * {@link #shouldDropLockedGameMessage(GameMessageS2CPacket, UUID)} so UniLogin's own chat
     * feedback (zero-sender CHAT messages) keeps passing.
     */
    private static final Set<Class<?>> LOCKED_INFO_DROP = Set.of(
            BossBarS2CPacket.class, DeathMessageS2CPacket.class, PlayerListHeaderS2CPacket.class,
            ScoreboardDisplayS2CPacket.class, ScoreboardObjectiveUpdateS2CPacket.class,
            ScoreboardPlayerUpdateS2CPacket.class, TeamS2CPacket.class);

    /** task-95: true when this other-player info packet must be dropped for a locked void player. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return packet != null && LOCKED_INFO_DROP.contains(packet.getClass());
    }

    /**
     * task-95 selective 1.17.1 chat filter (there is no separate clientbound player-chat packet):
     * <ul>
     *   <li>{@code MessageType.CHAT} with a non-zero sender UUID = other players' chat (or /me) →
     *       drop; {@code MessageType.CHAT} with the zero UUID = server/UniLogin feedback (guide,
     *       errors, success confirmations, logout line) → keep;</li>
     *   <li>{@code MessageType.SYSTEM} translatable {@code multiplayer.player.joined} /
     *       {@code multiplayer.player.left} / {@code multiplayer.player.joined.renamed} → drop so
     *       other players' names do not leak through join/leave broadcasts; other system messages
     *       and {@code GAME_INFO} (actionbar-class) → keep.</li>
     * </ul>
     */
    public static boolean shouldDropLockedGameMessage(GameMessageS2CPacket packet, UUID selfUuid) {
        try {
            if (packet == null) {
                return false;
            }
            MessageType location = packet.getLocation();
            if (location == MessageType.CHAT) {
                UUID sender = packet.getSender();
                return sender != null && !ZERO_UUID.equals(sender);
            }
            if (location == MessageType.SYSTEM) {
                Text message = packet.getMessage();
                if (message instanceof TranslatableText) {
                    String key = ((TranslatableText) message).getKey();
                    return "multiplayer.player.joined".equals(key)
                            || "multiplayer.player.left".equals(key)
                            || "multiplayer.player.joined.renamed".equals(key);
                }
            }
        } catch (Throwable ignored) {
            // best-effort classification: never drop if uncertain
        }
        return false;
    }

    /** exposed for diagnostics/tests (number of dropped other-player info classes). */
    public static int lockedInfoDropClassCount() {
        return LOCKED_INFO_DROP.size();
    }

    /** exposed for tests: simple names of the runtime locked-info drop classes. */
    public static Set<String> lockedInfoDropSimpleNames() {
        Set<String> out = new java.util.HashSet<>();
        for (Class<?> c : LOCKED_INFO_DROP) {
            out.add(c.getSimpleName());
        }
        return out;
    }
}
