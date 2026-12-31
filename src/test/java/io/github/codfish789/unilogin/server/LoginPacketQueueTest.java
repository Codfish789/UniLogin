package io.github.codfish789.unilogin.server;

import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.Packet201PlayerInfo;
import net.minecraft.network.packet.Packet206SetObjective;
import net.minecraft.network.packet.Packet207SetScore;
import net.minecraft.network.packet.Packet208SetDisplayObjective;
import net.minecraft.network.packet.Packet209SetPlayerTeam;
import net.minecraft.network.packet.Packet250CustomPayload;
import net.minecraft.network.packet.Packet3Chat;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class LoginPacketQueueTest {
    public int charged;

    @Test
    public void initialRosterDropsOtherPlayersWithoutGrowingTheSendQueue() throws Exception {
        List<Packet> queued = new ArrayList<Packet>();
        LoginPacketQueue guard = new LoginPacketQueue(queued, "Viewer", this,
                LoginPacketQueueTest.class.getField("charged"));
        Packet own = new Packet201PlayerInfo("Viewer", true, 0);
        Packet other = new Packet201PlayerInfo("SomeoneElse", true, 0);
        charged = 101 + other.getPacketSize() + 1;
        assertFalse(guard.add(other));
        assertEquals(101, charged);
        assertTrue(guard.add(own));
        assertEquals(101, charged);
        assertEquals(1, queued.size());
        assertSame(own, guard.remove(0));
        assertTrue(queued.isEmpty());
    }

    @Test
    public void handshakeRemainsAvailableButPrivateMetadataIsExcluded() {
        assertTrue(UniLoginRuntime.allowWhileLocked("Viewer", new Packet250CustomPayload()));
        assertFalse(UniLoginRuntime.allowWhileLocked("Viewer", new Packet3Chat()));
        assertFalse(UniLoginRuntime.allowWhileLocked("Viewer", new Packet206SetObjective()));
        assertFalse(UniLoginRuntime.allowWhileLocked("Viewer", new Packet207SetScore()));
        assertFalse(UniLoginRuntime.allowWhileLocked("Viewer", new Packet208SetDisplayObjective()));
        assertFalse(UniLoginRuntime.allowWhileLocked("Viewer", new Packet209SetPlayerTeam()));
    }
}
