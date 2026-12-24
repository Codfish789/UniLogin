package io.github.codfish789.unilogin.server;

import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.network.play.server.S3BPacketScoreboardObjective;
import net.minecraft.network.play.server.S3CPacketUpdateScore;
import net.minecraft.network.play.server.S3DPacketDisplayScoreboard;
import net.minecraft.network.play.server.S3EPacketTeams;
import net.minecraft.network.play.server.S40PacketDisconnect;
import net.minecraft.network.play.server.S45PacketTitle;
import net.minecraft.network.play.server.S47PacketPlayerListHeaderFooter;
import net.minecraft.scoreboard.IScoreObjectiveCriteria;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.ChatComponentText;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Retrofit 2026-12-25: pure policy tests for the locked-phase outbound privacy filter
 * ({@link OutboundGuard#shouldDropLockedOutbound}) and the self-only Tab predicate.
 */
public class OutboundInfoFilterTest {

    private final UUID self = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();

    @Test
    public void playerInfoOnlySelfAllowsOnlySelfEntries() {
        assertTrue(OutboundGuard.playerInfoOnlySelf(Collections.singletonList(self), self));
        assertTrue(OutboundGuard.playerInfoOnlySelf(Arrays.asList(self, self), self));
        assertFalse("any other player's entry must drop the packet",
                OutboundGuard.playerInfoOnlySelf(Arrays.asList(self, other), self));
        assertFalse(OutboundGuard.playerInfoOnlySelf(Collections.singletonList(other), self));
        assertFalse("empty player-info carries nothing useful while locked",
                OutboundGuard.playerInfoOnlySelf(Collections.<UUID>emptyList(), self));
        assertFalse(OutboundGuard.playerInfoOnlySelf(null, self));
        assertFalse(OutboundGuard.playerInfoOnlySelf(Collections.singletonList(null), self));
        assertFalse(OutboundGuard.playerInfoOnlySelf(Collections.singletonList(self), null));
    }

    @Test
    public void chatFilterKeepsOnlyOwnChatAndActionbar() {
        // other players' chat (type 0): dropped unless UniLogin itself is sending
        Packet<?> playerChat = new S02PacketChat(new ChatComponentText("<Other> hi"), (byte) 0);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(playerChat, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(playerChat, self, true));
        // system chat (join/leave/death): dropped unless UniLogin itself is sending
        Packet<?> systemChat = new S02PacketChat(new ChatComponentText("Other joined the game"), (byte) 1);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(systemChat, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(systemChat, self, true));
        // action bar (type 2): the native 1.8.9 UniLogin reminder, always allowed while locked
        Packet<?> actionbar = new S02PacketChat(new ChatComponentText("\u00a77Time left"), (byte) 2);
        assertFalse(OutboundGuard.shouldDropLockedOutbound(actionbar, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(actionbar, self, true));
    }

    @Test
    public void teamScoreboardObjectiveDisplayAndTabHeaderAreDroppedWhileLocked() {
        Scoreboard sb = new Scoreboard();
        ScoreObjective obj = sb.addScoreObjective("sidebar_obj", IScoreObjectiveCriteria.DUMMY);
        ScorePlayerTeam team = new ScorePlayerTeam(sb, "red");

        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3BPacketScoreboardObjective(obj, 0), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3BPacketScoreboardObjective(obj, 1), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3CPacketUpdateScore("Other", obj), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3DPacketDisplayScoreboard(1, obj), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3DPacketDisplayScoreboard(1, null), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3EPacketTeams(team, 0), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new S3EPacketTeams(team, 1), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(
                new S47PacketPlayerListHeaderFooter(new ChatComponentText("")), self, false));
    }

    @Test
    public void normalGameplayPacketsAreNeverMatchedByTheInfoFilter() {
        // Title CLEAR + kick/disconnect must pass so reminders are cleared and kicks delivered.
        assertFalse(OutboundGuard.shouldDropLockedOutbound(new S45PacketTitle(S45PacketTitle.Type.CLEAR, null), self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(
                new S40PacketDisconnect(new ChatComponentText("bye")), self, false));
    }
}
