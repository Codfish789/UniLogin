package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockEventS2CPacket;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkDeltaUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkRenderDistanceCenterS2CPacket;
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
import net.minecraft.network.packet.s2c.play.LightUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.LookAtS2CPacket;
import net.minecraft.network.packet.s2c.play.MobSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.PaintingSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ParticleS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerSpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.SetCameraEntityS2CPacket;
import net.minecraft.network.packet.s2c.play.UnloadChunkS2CPacket;
import net.minecraft.network.packet.s2c.play.VibrationS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldEventS2CPacket;
import net.minecraft.util.Identifier;

/**
 * task-77 security: outbound leak classification for locked players in the void waiting room.
 *
 * <p>Why this exists: the vanilla join sequence sends the overworld {@code GameJoin}, spawn
 * position, chunks (map_chunk), entity spawns/metadata and a position packet before the async
 * UniLogin preparation can teleport the player into {@code unilogin:void}. A vanilla/no-mod
 * client therefore used to receive overworld terrain/coordinates before the void switch. A
 * vanilla SPECTATOR can also send {@code SpectatorTeleportC2SPacket} to any entity UUID to make
 * the server load chunks/entity data around it (see task-77 / security-audit). This guard is the
 * outbound half (the C2S deny-list lives in {@code ServerPlayNetworkHandlerMixin}):
 *
 * <ul>
 *   <li><b>Before the void teleport</b> ({@code isolationVoidActive == false}): every chunk,
 *       respawn, position, spawn-position, entity/block/world-data packet is dropped, so the
 *       join→void window carries zero overworld map_chunk / spawn_entity / position.</li>
 *   <li><b>Once in void while still locked</b>: only position packets matching the void anchor,
 *       respawns for {@code unilogin:void}, and chunk/light/center packets within a bounded
 *       Chebyshev radius of the anchor's chunk are allowed. Any stale overworld chunk queued
 *       before the teleport (far from the anchor) and every entity/block packet is dropped.
 *       Title/subtitle/actionbar/chat/UI and the {@code unilogin:auth} custom payload are never
 *       touched.</li>
 * </ul>
 *
 * <p>Explicit {@code lockdown} and authenticated/exempt players never enter this filter (the
 * caller checks those states first), so normal world visibility and gameplay are unaffected.
 */
final class IsolationPacketGuard {
    private IsolationPacketGuard() {
    }

    /** Chunk radius around the void anchor whose chunk/light/center packets are legitimate. */
    private static final int VOID_CHUNK_RADIUS = 32;

    private static boolean nearVoidAnchor(int chunkX, int chunkZ, double anchorX, double anchorZ) {
        int ax = ((int) Math.floor(anchorX)) >> 4;
        int az = ((int) Math.floor(anchorZ)) >> 4;
        return Math.abs(chunkX - ax) <= VOID_CHUNK_RADIUS && Math.abs(chunkZ - az) <= VOID_CHUNK_RADIUS;
    }

    /**
     * True for any packet that can reveal pre-void (overworld) world data or position to a locked
     * player before the void teleport completed. Applied from the first JOIN tick onward.
     */
    static boolean isWorldLeakBeforeVoid(Packet<?> p) {
        return p instanceof ChunkDataS2CPacket
                || p instanceof ChunkDeltaUpdateS2CPacket
                || p instanceof UnloadChunkS2CPacket
                || p instanceof LightUpdateS2CPacket
                || p instanceof ChunkRenderDistanceCenterS2CPacket
                || p instanceof PlayerPositionLookS2CPacket
                || p instanceof PlayerRespawnS2CPacket
                || p instanceof PlayerSpawnPositionS2CPacket
                || isEntityOrBlockData(p);
    }

    /**
     * True for packets that must not reach a still-locked player who is already in void: position
     * packets for anything but the anchor, respawns for any other dimension, chunk/light/center
     * packets outside the anchor's bounded radius, and all entity/block/world-data packets. Stale
     * overworld chunks queued before the teleport are far from the anchor and get dropped here.
     */
    static boolean isWorldLeakWhileVoid(Packet<?> p, double anchorX, double anchorY, double anchorZ) {
        if (p instanceof PlayerPositionLookS2CPacket look) {
            return !(Math.abs(look.getX() - anchorX) <= 1e-3
                    && Math.abs(look.getY() - anchorY) <= 1e-3
                    && Math.abs(look.getZ() - anchorZ) <= 1e-3);
        }
        if (p instanceof PlayerRespawnS2CPacket respawn) {
            Identifier dim = respawn.getDimension().getValue();
            return dim == null || !IsolationPolicy.VOID_DIMENSION.equals(dim.toString());
        }
        if (p instanceof ChunkDataS2CPacket chunk) {
            return !nearVoidAnchor(chunk.getX(), chunk.getZ(), anchorX, anchorZ);
        }
        if (p instanceof LightUpdateS2CPacket light) {
            return !nearVoidAnchor(light.getChunkX(), light.getChunkZ(), anchorX, anchorZ);
        }
        if (p instanceof ChunkRenderDistanceCenterS2CPacket center) {
            return !nearVoidAnchor(center.getChunkX(), center.getChunkZ(), anchorX, anchorZ);
        }
        if (p instanceof ChunkDeltaUpdateS2CPacket || p instanceof UnloadChunkS2CPacket
                || p instanceof PlayerSpawnPositionS2CPacket) {
            return true;
        }
        return isEntityOrBlockData(p);
    }

    /** Entity spawn/tracking/animation and block/world-event data — never needed in the empty void. */
    private static boolean isEntityOrBlockData(Packet<?> p) {
        return p instanceof BlockUpdateS2CPacket
                || p instanceof BlockEventS2CPacket
                || p instanceof BlockBreakingProgressS2CPacket
                || p instanceof BlockEntityUpdateS2CPacket
                || p instanceof EntitySpawnS2CPacket
                || p instanceof MobSpawnS2CPacket
                || p instanceof PlayerSpawnS2CPacket
                || p instanceof ExperienceOrbSpawnS2CPacket
                || p instanceof PaintingSpawnS2CPacket
                || p instanceof EntityTrackerUpdateS2CPacket
                || p instanceof EntityAttributesS2CPacket
                || p instanceof EntityEquipmentUpdateS2CPacket
                || p instanceof EntityVelocityUpdateS2CPacket
                || p instanceof EntityPositionS2CPacket
                || p instanceof EntityS2CPacket
                || p instanceof EntitySetHeadYawS2CPacket
                || p instanceof EntityAnimationS2CPacket
                || p instanceof EntityAttachS2CPacket
                || p instanceof EntityPassengersSetS2CPacket
                || p instanceof EntityStatusEffectS2CPacket
                || p instanceof EntityStatusS2CPacket
                || p instanceof LookAtS2CPacket
                || p instanceof SetCameraEntityS2CPacket
                || p instanceof WorldEventS2CPacket
                || p instanceof ParticleS2CPacket
                || p instanceof ExplosionS2CPacket
                || p instanceof VibrationS2CPacket;
    }
}
