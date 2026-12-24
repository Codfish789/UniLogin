package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.Test;

/**
 * Regression guard for the P0 cross-loader discriminator bug (task-26, found on 1.20.1-Forge
 * 47.4.32): Forge's IndexedMessageCodec looks up the outgoing wire discriminator by message class,
 * so nine registrations sharing one {@code WireMessage.class} would all encode with one index.
 * This 1.18.2/40.2.34 port keeps the same safe raw-wire path (verified by real raw E2E). Outbound frames must
 * therefore use raw custom payloads with an explicit {@code [type] || appFrame} wire envelope, and
 * never {@code SimpleChannel.send}.
 */
class NetworkWireTest {
    private static String source(String relative) throws Exception {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    @Test
    void wireEnvelopeIsTypeThenAppFrameForEveryMessageType() {
        Set<Integer> seen = new HashSet<>();
        for (int type : Protocol.MESSAGE_TYPES) {
            assertTrue(seen.add(type), "message types must be unique");
            byte[] frame = new byte[]{(byte) 0x55, (byte) 0x4c, (byte) 0x47, (byte) 0x4e, 0, 1, (byte) type, 9, 8, 7};
            byte[] wire = Network.buildWire(type, frame);
            assertEquals(frame.length + 1, wire.length);
            assertEquals(type, wire[0] & 0xff, "discriminator must equal messageType");
            assertArrayEquals(frame, java.util.Arrays.copyOfRange(wire, 1, wire.length),
                    "appFrame must follow the discriminator unchanged");
        }
        assertEquals(9, seen.size(), "exactly the nine registered message types");
        // Direction groups both keep their own discriminator (S2C 0x01..0x06, C2S 0x11..0x13).
        assertEquals(0x01, Network.buildWire(Protocol.S2C_AUTH_CHALLENGE, new byte[]{1})[0] & 0xff);
        assertEquals(0x13, Network.buildWire(Protocol.C2S_AUTH_SUBMIT, new byte[]{1})[0] & 0xff);
        assertThrows(IllegalArgumentException.class, () -> Network.buildWire(0x100, new byte[]{1}));
        assertThrows(IllegalArgumentException.class,
                () -> Network.buildWire(0x01, new byte[Protocol.HARD_MAX_FRAME + 1]));
    }

    @Test
    void serverSendPathIsRawOnlyNotSimpleChannel() throws Exception {
        String src = source("src/main/java/io/github/codfish789/unilogin/forge/Network.java");
        // The buggy branch: SimpleChannel.send / isRemotePresent / PacketDistributor must not exist.
        assertFalse(src.contains("CHANNEL.send("), "S2C must not use SimpleChannel.send (class->index collision)");
        assertFalse(src.contains("isRemotePresent"), "S2C must not choose SimpleChannel based on isRemotePresent");
        assertFalse(src.contains("PacketDistributor"), "S2C must not use PacketDistributor");
        // The raw path with the explicit wire envelope must be present.
        assertTrue(src.contains("new ClientboundCustomPayloadPacket(CHANNEL_ID, buf)"),
                "S2C must send a raw ClientboundCustomPayloadPacket on unilogin:auth");
        assertTrue(src.contains("buildWire(type, appFrame)"), "S2C must use the [type]||appFrame wire builder");
        // Receive path (nine index registrations) must stay in place for both sides.
        assertTrue(src.contains("CHANNEL.registerMessage(type, WireMessage.class"), "receive registrations kept");
        assertTrue(src.contains("NetworkRegistry.newSimpleChannel(CHANNEL_ID, () -> \"1\", v -> true, v -> true)"),
                "accept-all channel predicates kept");
    }

    @Test
    void clientSendPathIsRawOnlyWithExplicitDiscriminator() throws Exception {
        String src = source("src/main/java/io/github/codfish789/unilogin/client/ClientState.java");
        assertFalse(src.contains("sendToServer("), "C2S must not use SimpleChannel.sendToServer");
        assertFalse(src.contains("CHANNEL.send("), "C2S must not use SimpleChannel.send");
        assertTrue(src.contains("new ServerboundCustomPayloadPacket(Network.CHANNEL_ID, buf)"),
                "C2S must send a raw ServerboundCustomPayloadPacket");
        assertTrue(src.contains("Network.buildWire(type, appFrame)"), "C2S must use the [type]||appFrame wire builder");
        assertTrue(src.contains("mc.getConnection().send("), "C2S must use the vanilla connection send path");
    }
}
