package io.github.codfish789.unilogin.server;

import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketScoreboardObjective;
import net.minecraft.network.play.server.SPacketUpdateScore;
import net.minecraft.network.play.server.SPacketDisplayObjective;
import net.minecraft.network.play.server.SPacketTeams;
import net.minecraft.network.play.server.SPacketUpdateBossInfo;
import net.minecraft.network.play.server.SPacketDisconnect;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.network.play.server.SPacketPlayerListHeaderFooter;
import net.minecraft.scoreboard.IScoreCriteria;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.text.TextComponentString;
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
        Packet<?> playerChat = new SPacketChat(new TextComponentString("<Other> hi"), (byte) 0);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(playerChat, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(playerChat, self, true));
        // system chat (join/leave/death): dropped unless UniLogin itself is sending
        Packet<?> systemChat = new SPacketChat(new TextComponentString("Other joined the game"), (byte) 1);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(systemChat, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(systemChat, self, true));
        // action bar (type 2): the native 1.9.4 UniLogin reminder, always allowed while locked
        Packet<?> actionbar = new SPacketChat(new TextComponentString("\u00a77Time left"), (byte) 2);
        assertFalse(OutboundGuard.shouldDropLockedOutbound(actionbar, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(actionbar, self, true));
    }

    @Test
    public void teamScoreboardObjectiveDisplayAndTabHeaderAreDroppedWhileLocked() {
        Scoreboard sb = new Scoreboard();
        ScoreObjective obj = sb.addScoreObjective("sidebar_obj", IScoreCriteria.DUMMY);
        ScorePlayerTeam team = new ScorePlayerTeam(sb, "red");

        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketScoreboardObjective(obj, 0), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketScoreboardObjective(obj, 1), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketUpdateScore("Other", obj), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketDisplayObjective(1, obj), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketDisplayObjective(1, null), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketTeams(team, 0), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(new SPacketTeams(team, 1), self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(
                new SPacketPlayerListHeaderFooter(new TextComponentString("")), self, false));
    }

    @Test
    public void bossBarPacketsAreDroppedWhileLockedAndNormalPacketsPass() {
        net.minecraft.world.BossInfoServer bar = new net.minecraft.world.BossInfoServer(
                new TextComponentString("Boss"), net.minecraft.world.BossInfo.Color.PURPLE,
                net.minecraft.world.BossInfo.Overlay.PROGRESS);
        assertTrue("1.9.4 BossBar ADD must be hidden while locked",
                OutboundGuard.shouldDropLockedOutbound(new SPacketUpdateBossInfo(
                        SPacketUpdateBossInfo.Operation.ADD, bar), self, false));
        assertTrue("1.9.4 BossBar UPDATE must be hidden while locked",
                OutboundGuard.shouldDropLockedOutbound(new SPacketUpdateBossInfo(
                        SPacketUpdateBossInfo.Operation.UPDATE_PCT, bar), self, false));
        assertFalse("deliberate REMOVE packets sent inside the bypass window are handled by callers, not this predicate",
                OutboundGuard.shouldDropLockedOutbound(new SPacketDisconnect(new TextComponentString("bye")), self, false));
    }
    @Test
    public void normalGameplayPacketsAreNeverMatchedByTheInfoFilter() {
        // Title CLEAR + kick/disconnect must pass so reminders are cleared and kicks delivered.
        assertFalse(OutboundGuard.shouldDropLockedOutbound(new SPacketTitle(SPacketTitle.Type.CLEAR, null), self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(
                new SPacketDisconnect(new TextComponentString("bye")), self, false));
    }
}
