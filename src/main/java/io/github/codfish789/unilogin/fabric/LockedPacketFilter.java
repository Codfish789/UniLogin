package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.fabric.mixin.GameMessageS2CPacketAccessor;
import net.minecraft.network.MessageType;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkRenderDistanceCenterS2CPacket;
import net.minecraft.network.packet.s2c.play.CombatEventS2CPacket;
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
import net.minecraft.network.packet.s2c.play.ExperienceOrbSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.ItemPickupAnimationS2CPacket;
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.LookAtS2CPacket;
import net.minecraft.network.packet.s2c.play.MapUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.MobSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.NbtQueryResponseS2CPacket;
import net.minecraft.network.packet.s2c.play.PaintingSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundFromEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundIdS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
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
import net.minecraft.network.packet.s2c.play.WorldBorderS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableText;
import net.minecraft.util.Util;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * task-76/82 runtime outbound filter for locked void players on Minecraft 1.16.5. Mirrors
 * {@link io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy} using class literals
 * (production packet names are remapped, so runtime checks must not rely on simple-name strings).
 *
 * <p><b>Pre-void (P1-2):</b> drops world-data / entity / position / block / particle / sound / map /
 * world-border S2C packets while the locked player is still in the overworld join window before
 * {@code isolationVoidActive}. Deliberately NOT dropped: GameJoin, respawn, custom payload,
 * keep-alive, chat/command UI, title/subtitle/actionbar, player list, command tree, recipes,
 * inventory, abilities, game state, metadata, health, experience, screen packets. Once the void
 * flag is set (before the void teleport), the pre-void filter is off so void chunks/position pass.</p>
 *
 * <p><b>Other-player info (P2, whole locked episode):</b> drops boss bars, tab header/footer,
 * scoreboard and team packets; player list packets are filtered entry-by-entry to self in the
 * mixin; other players' chat / join-leave / death messages (all travel as GameMessageS2CPacket in
 * 1.16.5) are dropped via {@link #isHiddenOtherPlayerMessage(GameMessageS2CPacket)}. UniLogin's own
 * system messages are LiteralText with the NIL sender and pass.</p>
 */
public final class LockedPacketFilter {
    private LockedPacketFilter() {
    }

    private static Set<Class<?>> set(Class<?>... classes) {
        return Collections.unmodifiableSet(new LinkedHashSet<Class<?>>(Arrays.asList(classes)));
    }

    private static final Set<Class<?>> PRE_VOID_DROP = set(
            BlockBreakingProgressS2CPacket.class, BlockEntityUpdateS2CPacket.class,
            BlockEventS2CPacket.class, BlockUpdateS2CPacket.class, ChunkDataS2CPacket.class,
            ChunkDeltaUpdateS2CPacket.class, ChunkRenderDistanceCenterS2CPacket.class,
            CombatEventS2CPacket.class, EntitiesDestroyS2CPacket.class,
            EntityAnimationS2CPacket.class, EntityAttachS2CPacket.class,
            EntityAttributesS2CPacket.class, EntityEquipmentUpdateS2CPacket.class,
            EntityPassengersSetS2CPacket.class, EntityPositionS2CPacket.class, EntityS2CPacket.class,
            EntitySetHeadYawS2CPacket.class, EntitySpawnS2CPacket.class,
            EntityStatusEffectS2CPacket.class, EntityStatusS2CPacket.class,
            EntityTrackerUpdateS2CPacket.class, EntityVelocityUpdateS2CPacket.class,
            ExperienceOrbSpawnS2CPacket.class, ExplosionS2CPacket.class,
            ItemPickupAnimationS2CPacket.class, LightUpdateS2CPacket.class, LookAtS2CPacket.class,
            MapUpdateS2CPacket.class, MobSpawnS2CPacket.class, NbtQueryResponseS2CPacket.class,
            PaintingSpawnS2CPacket.class, ParticleS2CPacket.class,
            PlaySoundFromEntityS2CPacket.class, PlaySoundIdS2CPacket.class,
            PlaySoundS2CPacket.class, PlayerPositionLookS2CPacket.class,
            PlayerSpawnPositionS2CPacket.class, PlayerSpawnS2CPacket.class,
            RemoveEntityStatusEffectS2CPacket.class, SetCameraEntityS2CPacket.class,
            SignEditorOpenS2CPacket.class, StopSoundS2CPacket.class, UnloadChunkS2CPacket.class,
            VehicleMoveS2CPacket.class, WorldBorderS2CPacket.class, WorldEventS2CPacket.class);

    /** task-82: other-player information channels dropped for the whole locked episode. */
    private static final Set<Class<?>> LOCKED_INFO_DROP = set(
            BossBarS2CPacket.class, PlayerListHeaderS2CPacket.class,
            PlayerSpawnPositionS2CPacket.class, ScoreboardDisplayS2CPacket.class,
            ScoreboardObjectiveUpdateS2CPacket.class, ScoreboardPlayerUpdateS2CPacket.class,
            TeamS2CPacket.class, WorldBorderS2CPacket.class);

    /** true when this outbound packet must be dropped during the pre-void join window. */
    public static boolean shouldDropPreVoid(Packet<?> packet) {
        return packet != null && PRE_VOID_DROP.contains(packet.getClass());
    }

    /** task-82: true when this other-player info packet must be dropped for a locked void player. */
    public static boolean shouldDropLockedInfo(Packet<?> packet) {
        return packet != null && LOCKED_INFO_DROP.contains(packet.getClass());
    }

    /**
     * 1.16.5 counterpart of the 1.20.1 other-player info drops: other players' chat, /msg, join/leave
     * and death messages all arrive as {@link GameMessageS2CPacket}. UniLogin's own messages are
     * LiteralText (or our localized literal templates) with the NIL sender UUID and are kept.
     * A non-NIL sender on a CHAT message identifies another player's chat/death broadcast.
     * Translable keys for chat broadcasts ({@code chat.type.*}), private messages
     * ({@code commands.message.display.*}), join/leave and death messages are hidden as well.
     */
    public static boolean isHiddenOtherPlayerMessage(GameMessageS2CPacket packet) {
        if (packet == null) {
            return false;
        }
        try {
            Text content;
            MessageType location;
            java.util.UUID sender;
            try {
                // Production (dedicated 1.16.5 server): the client-only GameMessageS2CPacket
                // getters are stripped from the runtime jar, so read the fields via Mixin accessor.
                GameMessageS2CPacketAccessor acc = (GameMessageS2CPacketAccessor) (Object) packet;
                content = acc.unilogin$message();
                location = acc.unilogin$location();
                sender = acc.unilogin$sender();
            } catch (Throwable notMixinDevRuntime) {
                // Unit-test runtime (merged named jar, no Mixin applied): named getters exist.
                content = (Text) packet.getClass().getMethod("getMessage").invoke(packet);
                location = (MessageType) packet.getClass().getMethod("getLocation").invoke(packet);
                sender = (java.util.UUID) packet.getClass().getMethod("getSender").invoke(packet);
            }
            if (content instanceof TranslatableText) {
                String key = ((TranslatableText) content).getKey();
                if (key != null && (key.startsWith("chat.type.")
                        || key.startsWith("commands.message.display.")
                        || key.startsWith("death.")
                        || "multiplayer.player.joined".equals(key)
                        || "multiplayer.player.left".equals(key)
                        || "multiplayer.player.joined.renamed".equals(key))) {
                    return true;
                }
            }
            if (location == MessageType.CHAT && sender != null && !Util.NIL_UUID.equals(sender)) {
                return true;
            }
            return false;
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
