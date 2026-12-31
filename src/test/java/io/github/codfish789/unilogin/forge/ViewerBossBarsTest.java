package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SUpdateBossInfoPacket;
import net.minecraft.network.play.server.SUpdateBossInfoPacket.Operation;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.world.BossInfo;
import net.minecraft.world.ServerBossInfo;

import org.junit.jupiter.api.Test;

class ViewerBossBarsTest {
    @Test
    void bossBarMembershipAndUpdatesArePerConnection() throws Exception {
        ViewerBossBars view = new ViewerBossBars();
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
        assertTrue(new ViewerBossBars().bossPackets(false).isEmpty());
        PacketBuffer data = new PacketBuffer(Unpooled.buffer());
        try {
            view.bossPackets(true).get(0).writePacketData(data);
            assertEquals(bar.getUniqueId(), data.readUniqueId());
            assertEquals(Operation.REMOVE, data.readEnumValue(Operation.class));
            assertEquals(0, data.readableBytes());
        } finally {
            data.release();
        }
        view.remember(new SUpdateBossInfoPacket(Operation.REMOVE, bar));
        view.remember(update);
        assertTrue(view.bossPackets(false).isEmpty());
        assertTrue(view.bossPackets(true).isEmpty());
    }
}
