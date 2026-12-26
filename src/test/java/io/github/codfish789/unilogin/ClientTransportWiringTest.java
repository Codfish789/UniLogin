package io.github.codfish789.unilogin;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Static regression tests for two real-client-only defects found during task-166 real
 * 1.21.11 NeoForge client verification (no Minecraft classes are loaded):
 *
 * <ul>
 *   <li>NeoForge 21.11.48 {@code ClientNetworkRegistry.setup()} hard-crashes the client when a
 *       clientbound payload was registered without a client-side handler. The 3-arg
 *       {@code playBidirectional(type, codec, serverHandler)} overload passes a null client
 *       handler, so both handlers must be supplied (4-arg overload).</li>
 *   <li>sec-auditor addendum6: the locked-info outbound filter must recurse into
 *       {@code ClientboundBundlePacket} sub-packets, otherwise bundled Team/Score/BossBar/
 *       Waypoint/player_info updates bypass the hidden-info filter.</li>
 * </ul>
 */
class ClientTransportWiringTest {
    private static String source(String relative) throws Exception {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    @Test
    void bidirectionalPayloadRegistrationSuppliesClientHandler() throws Exception {
        String src = source("src/main/java/io/github/codfish789/unilogin/protocol/NetworkHandler.java");
        assertTrue(src.contains("registrar.playBidirectional(PAYLOAD_TYPE, UniLoginPayload.STREAM_CODEC,\n                NetworkHandler::handle, NetworkHandler::handle);"),
                "NetworkHandler must use the 4-arg playBidirectional with a client handler (NeoForge 21.11)");
        assertFalse(src.contains("registrar.playBidirectional(PAYLOAD_TYPE, UniLoginPayload.STREAM_CODEC, NetworkHandler::handle);"),
                "3-arg playBidirectional leaves the clientbound handler null -> real client startup crash");
    }

    @Test
    void lockedInfoFilterRecursesIntoBundlePackets() throws Exception {
        String src = source("src/main/java/io/github/codfish789/unilogin/core/isolation/LockedPacketFilter.java");
        String locked = src.substring(src.indexOf("public static Packet<?> filterOutbound"),
                src.indexOf("public static boolean isJoinLeaveSystemMessage"));
        assertTrue(locked.contains("packet instanceof ClientboundBundlePacket bundle"),
                "locked-info outbound filter must handle ClientboundBundlePacket");
        assertTrue(locked.contains("bundle.subPackets()") && locked.contains("new ClientboundBundlePacket(kept)"),
                "bundle sub-packets must be filtered recursively and the kept list rebuilt");
        assertTrue(src.contains("ClientboundBundlePacket") && src.contains("isPreVoidDrop"),
                "PRE_VOID bundle drop must remain intact");
    }

    @Test
    void lockedMoveOnlyTeleportsWhenPositionActuallyChanged() throws Exception {
        String src = source("src/main/java/io/github/codfish789/unilogin/core/AuthManager.java");
        String m = src.substring(src.indexOf("public boolean onLockedMovePacket"), src.indexOf("public void resyncVisibilityAfterAuth"));
        assertTrue(m.contains("IsolationPolicy.movedBeyond(") && m.contains("if (hasPosition && moved) {"),
                "unchanged-position PosRot must pass through to vanilla (otherwise teleport<->PosRot loop resets look)");
        int movedCheck = m.indexOf("if (hasPosition && moved) {");
        int teleport = m.indexOf("player.connection.teleport(spot.x(), spot.y(), spot.z(), yaw, pitch)");
        assertTrue(movedCheck > 0 && teleport > movedCheck, "teleport only after the moved-beyond-epsilon guard");
    }
}