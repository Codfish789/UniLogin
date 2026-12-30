package io.github.codfish789.unilogin.server;

import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.play.server.S3BPacketScoreboardObjective;
import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.*;

public class InitialRosterTest {
    @Test
    public void initialFilterIsBoundToTheConnectionBeforeSessionCreation() {
        UUID id = UUID.randomUUID();
        OutboundGuard.Sink sink = new OutboundGuard.Sink() {
            @Override
            public boolean isLocked(UUID viewer) {
                return false;
            }
        };
        EmbeddedChannel channel = new EmbeddedChannel(new ChannelInboundHandlerAdapter());
        try {
            channel.pipeline().addLast(InboundGuard.PACKET_HANDLER_NAME, new ChannelInboundHandlerAdapter());
            OutboundGuard guard = OutboundGuard.install(channel, id, sink, true);
            assertNotNull(guard);
            S3BPacketScoreboardObjective objective = new S3BPacketScoreboardObjective();
            channel.writeOutbound(objective);
            assertNull(channel.readOutbound());
            assertNull(OutboundGuard.install(channel, UUID.randomUUID(), sink, false));
            assertSame(guard, OutboundGuard.install(channel, id, sink, false));
            assertTrue(guard.finishJoin());
            assertFalse(guard.finishJoin());
            channel.writeOutbound(objective);
            assertSame(objective, channel.readOutbound());
        } finally {
            channel.close();
        }
    }
}
