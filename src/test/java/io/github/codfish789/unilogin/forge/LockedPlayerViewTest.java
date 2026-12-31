package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SChatPacket;
import net.minecraft.network.play.server.SCombatPacket;
import net.minecraft.network.play.server.SDisplayObjectivePacket;
import net.minecraft.network.play.server.SPlayerListHeaderFooterPacket;
import net.minecraft.network.play.server.SPlayerListItemPacket;
import net.minecraft.network.play.server.SScoreboardObjectivePacket;
import net.minecraft.network.play.server.STeamsPacket;
import net.minecraft.network.play.server.STitlePacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket.Operation;
import net.minecraft.network.play.server.SUpdateScorePacket;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.world.BossInfo;
import net.minecraft.world.server.ServerBossInfo;

import org.junit.jupiter.api.Test;

class LockedPlayerViewTest {
    @Test
    void publicMetadataIsPrivateDuringLoginButReminderTitlesAreNot() {
        assertTrue(LockedPlayerView.privatePacket(new SChatPacket()));
        assertTrue(LockedPlayerView.privatePacket(new SCombatPacket()));
        assertTrue(LockedPlayerView.privatePacket(new SPlayerListItemPacket()));
        assertTrue(LockedPlayerView.privatePacket(new SPlayerListHeaderFooterPacket()));
        assertTrue(LockedPlayerView.privatePacket(new STeamsPacket()));
        assertTrue(LockedPlayerView.privatePacket(new SScoreboardObjectivePacket()));
        assertTrue(LockedPlayerView.privatePacket(new SDisplayObjectivePacket()));
        assertTrue(LockedPlayerView.privatePacket(new SUpdateScorePacket()));
        assertTrue(LockedPlayerView.privatePacket(new SUpdateBossInfoPacket()));
        assertFalse(LockedPlayerView.privatePacket(new STitlePacket()));
    }

    @Test
    void bossBarMembershipAndUpdatesArePerConnection() throws Exception {
        LockedPlayerView view = new LockedPlayerView();
        ServerBossInfo bar = new ServerBossInfo(new StringTextComponent("Hidden"),
                BossInfo.Color.BLUE, BossInfo.Overlay.PROGRESS);
        SUpdateBossInfoPacket add = new SUpdateBossInfoPacket(Operation.ADD, bar);
        SUpdateBossInfoPacket update = new SUpdateBossInfoPacket(Operation.UPDATE_PCT, bar);
        view.remember(add);
        view.remember(update);
        view.remember(update);
        assertEquals(2, view.bossPackets(false).size());
        assertSame(add, view.bossPackets(false).get(0));
        assertSame(update, view.bossPackets(false).get(1));
        assertTrue(new LockedPlayerView().bossPackets(false).isEmpty());
        PacketBuffer data = new PacketBuffer(Unpooled.buffer());
        try {
            view.bossPackets(true).get(0).writePacketData(data);
            assertEquals(bar.getUniqueId(), data.readUniqueId());
            assertEquals(Operation.REMOVE, data.readEnumValue(Operation.class));
            assertEquals(0, data.readableBytes());
            LockedPlayerView.emptyHeader().writePacketData(data);
            assertEquals("", data.readTextComponent().getString());
            assertEquals("", data.readTextComponent().getString());
        } finally {
            data.release();
        }
        view.remember(new SUpdateBossInfoPacket(Operation.REMOVE, bar));
        view.remember(update);
        assertTrue(view.bossPackets(false).isEmpty());
        assertTrue(view.bossPackets(true).isEmpty());
    }
}
