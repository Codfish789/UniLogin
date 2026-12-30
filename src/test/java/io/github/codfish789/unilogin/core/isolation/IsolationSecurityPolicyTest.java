package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

import org.junit.jupiter.api.Test;

/**
 * 2026-12-25 P0-1/P1-2/P2 static audit of the 1.20.2 security tables, cross-checked against the
 * real Minecraft/Forge classes on the compile/test classpath:
 * <ul>
 *   <li>every C2S allow-list entry exists and has a real {@code ServerGamePacketListenerImpl}
 *       handler;</li>
 *   <li>every {@code Serverbound*} handler packet in 1.20.2 is either on the allow-list or denied
 *       by default (the central {@code shouldHandleMessage} gate); movement/interaction/creative/
 *       query/spectate packets are NOT on the allow-list;</li>
 *   <li>every pre-void S2C drop / locked-info class exists in 1.20.2; mandatory delivery classes
 *       (Login/Respawn/title/subtitle/actionbar/clear/custom payload/keep-alive/system chat) are
 *       not in any drop set;</li>
 *   <li>the 1.20.2 filter actually keeps title/actionbar/chat packets on the locked episode.</li>
 * </ul>
 */
final class IsolationSecurityPolicyTest {
    private static final ClassLoader CL = IsolationSecurityPolicyTest.class.getClassLoader();

    private static Class<?> findPacket(String simple) {
        for (String pkg : new String[]{"net.minecraft.network.protocol.game.",
                "net.minecraft.network.protocol.common."}) {
            try {
                return Class.forName(pkg + simple, false, CL);
            } catch (Throwable ignored) {
                // try next package
            }
        }
        return null;
    }

    @Test
    void allowListEntriesExistAndHaveHandlersIn1_20_4() throws Exception {
        Set<String> handlerPackets = new TreeSet<>();
        // KeepAlive / CustomPayload handlers are declared on ServerCommonPacketListenerImpl; all
        // play packets are handled by ServerGamePacketListenerImpl (which extends it).
        for (Class<?> listener : new Class<?>[]{ServerCommonPacketListenerImpl.class,
                ServerGamePacketListenerImpl.class}) {
            for (Method m : listener.getDeclaredMethods()) {
                if (!m.getName().startsWith("handle") || m.getParameterCount() != 1) {
                    continue;
                }
                Class<?> p = m.getParameterTypes()[0];
                String n = p.getSimpleName();
                if (n.startsWith("Serverbound")) {
                    handlerPackets.add(n);
                }
            }
        }
        assertTrue(handlerPackets.size() >= 35, "1.20.2 has 35+ serverbound play handlers: " + handlerPackets.size());
        assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundChunkBatchReceivedPacket"),
                "1.20.2+ chunk-batch flow-control ACK must pass or void chunk streaming stalls");
        for (String n : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertNotNull(findPacket(n), "allow-listed class missing in 1.20.2: " + n);
            assertTrue(handlerPackets.contains(n), "allow-listed class has no ServerGamePacketListenerImpl handler: " + n);
        }
        // Default-deny means everything else is blocked at shouldHandleMessage. Assert the obvious
        // dangerous ones are NOT allow-listed.
        assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundChatAckPacket"),
                "H-01: chat ack must pass while locked to keep signed chat chain intact");
        assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed("ServerboundChatSessionUpdatePacket"),
                "H-01: chat session update must pass while locked to keep signed chat session intact");
        for (String banned : new String[]{
                "ServerboundTeleportToEntityPacket", "ServerboundMovePlayerPacket",
                "ServerboundPlayerActionPacket", "ServerboundUseItemOnPacket", "ServerboundUseItemPacket",
                "ServerboundInteractPacket", "ServerboundContainerClickPacket",
                "ServerboundSetCreativeModeSlotPacket", "ServerboundClientCommandPacket",
                "ServerboundBlockEntityTagQuery", "ServerboundEntityTagQuery",
                "ServerboundSetCommandBlockPacket", "ServerboundSetStructureBlockPacket",
                "ServerboundJigsawGeneratePacket", "ServerboundEditBookPacket",
                "ServerboundSignUpdatePacket", "ServerboundMoveVehiclePacket",
                "ServerboundPlayerCommandPacket", "ServerboundPlayerInputPacket",
                "ServerboundPlayerAbilitiesPacket", "ServerboundSetCarriedItemPacket",
                "ServerboundPongPacket", "ServerboundResourcePackPacket",
                "ServerboundConfigurationAcknowledgedPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(banned),
                    "dangerous packet must not be allow-listed: " + banned);
            assertNotNull(findPacket(banned), "expected 1.20.2 C2S class exists: " + banned);
        }
        int denied = 0;
        for (String n : handlerPackets) {
            if (!IsolationSecurityPolicy.isLockedC2SAllowed(n)) {
                denied++;
            }
        }
        assertTrue(denied >= 28, "default-deny covers all non-allow packages (" + denied + ")");
    }

    @Test
    void dropSetsExistIn1_20_4AndNeverDropMandatoryDeliveryPackets() throws Exception {
        for (String n : IsolationSecurityPolicy.PRE_VOID_S2C_DROP) {
            assertNotNull(findPacket(n), "pre-void drop class missing in 1.20.2: " + n);
        }
        for (String n : IsolationSecurityPolicy.LOCKED_INFO_DROP) {
            assertNotNull(findPacket(n), "locked-info drop class missing in 1.20.2: " + n);
        }
        Set<String> allDrops = new HashSet<>(IsolationSecurityPolicy.PRE_VOID_S2C_DROP);
        allDrops.addAll(IsolationSecurityPolicy.LOCKED_INFO_DROP);
        for (String keep : new String[]{
                "ClientboundLoginPacket", "ClientboundRespawnPacket", "ClientboundCustomPayloadPacket",
                "ClientboundKeepAlivePacket", "ClientboundSetTitlesAnimationPacket",
                "ClientboundSetTitleTextPacket", "ClientboundSetSubtitleTextPacket",
                "ClientboundSetActionBarTextPacket", "ClientboundClearTitlesPacket",
                "ClientboundSystemChatPacket", "ClientboundCommandsPacket",
                "ClientboundPlayerAbilitiesPacket", "ClientboundSetCarriedItemPacket",
                "ClientboundContainerSetContentPacket", "ClientboundSetHealthPacket",
                "ClientboundSetExperiencePacket", "ClientboundGameEventPacket",
                "ClientboundChangeDifficultyPacket"}) {
            assertFalse(allDrops.contains(keep), "mandatory delivery packet must never be dropped: " + keep);
        }
        // 1.20.2 already removed ClientboundAddPlayerPacket and ClientboundPingPacket; neither may linger.
        assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains("ClientboundAddPlayerPacket"));
        assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains("ClientboundPingPacket"));
        // Actual instanceof behavior for representative packets.
        // ClientboundSetDefaultSpawnPositionPacket is a pure position/spawn leak (no registry init).
        assertTrue(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropPreVoid(
                new ClientboundSetDefaultSpawnPositionPacket(BlockPos.ZERO, 0.0F)));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropPreVoid(
                new ClientboundSetTitleTextPacket(Component.literal("[ Login ]"))));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropPreVoid(
                new ClientboundSetSubtitleTextPacket(Component.literal("/login"))));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropPreVoid(
                new ClientboundSetActionBarTextPacket(Component.literal("Time left: 9s"))));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropPreVoid(
                new ClientboundClearTitlesPacket(true)));
        assertFalse(io.github.codfish789.unilogin.forge.ForgeLockedPacketFilter.shouldDropPreVoid(
                new ClientboundSystemChatPacket(Component.literal("[UniLogin] hi"), false)));
    }

    @Test
    void lockedInfoClassificationIsExplicit() {
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundBossEventPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundSetPlayerTeamPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundSetObjectivePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundSetScorePacket"));
        // ClientboundResetScorePacket was introduced in 1.20.3; 1.20.2 removes scores via
        // ClientboundSetScorePacket(Method.REMOVE), which is covered above.
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundResetScorePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundSetDisplayObjectivePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundTabListPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundPlayerInfoUpdatePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundPlayerInfoRemovePacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundPlayerChatPacket"),
                "H-01: signed player chat is suppressed at sendPlayerChatMessage HEAD, not dropped in send()");
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundSystemChatPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundSetActionBarTextPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoDrop("ClientboundBossEventPacket "),
                "lookup is exact; no silent trimming that could mismatch the runtime classifier");
    }
}
