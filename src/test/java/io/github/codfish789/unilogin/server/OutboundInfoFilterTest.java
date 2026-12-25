package io.github.codfish789.unilogin.server;

import net.minecraft.network.Packet;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketScoreboardObjective;
import net.minecraft.network.play.server.SPacketUpdateScore;
import net.minecraft.network.play.server.SPacketDisplayObjective;
import net.minecraft.network.play.server.SPacketTeams;
import net.minecraft.network.play.server.SPacketDisconnect;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.network.play.server.SPacketPlayerListHeaderFooter;
import net.minecraft.scoreboard.IScoreCriteria;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.network.play.server.SPacketUpdateBossInfo;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.world.BossInfo;
import net.minecraft.world.BossInfoServer;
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
    public void chatFilterKeepsOnlyOwnChatAndNativeActionbarPasses() {
        // 1.11.2: all SPacketChat types (0 chat, 1 system) are hidden while locked unless
        // UniLogin itself is sending the line.
        Packet<?> playerChat = new SPacketChat(new TextComponentString("<Other> hi"), (byte) 0);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(playerChat, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(playerChat, self, true));
        Packet<?> systemChat = new SPacketChat(new TextComponentString("Other joined the game"), (byte) 1);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(systemChat, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(systemChat, self, true));
        // 1.11.2 has native SPacketTitle.Type.ACTIONBAR: our own reminder action bar must
        // pass (the 1.8.9 S02 type=2 hack is gone).
        Packet<?> actionbar = new SPacketTitle(SPacketTitle.Type.ACTIONBAR,
                new TextComponentString("\u00a77Time left: \u00a76\u00a7l3s"));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(actionbar, self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(actionbar, self, true));
        Packet<?> title = new SPacketTitle(SPacketTitle.Type.TITLE, new TextComponentString("[ Login ]"));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(title, self, false));
    }

    @Test
    public void bossBarUpdatesAreDroppedWhileLocked() {
        BossInfoServer boss = new BossInfoServer(new TextComponentString("Boss"),
                BossInfo.Color.RED, BossInfo.Overlay.PROGRESS);
        Packet<?> add = new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.ADD, boss);
        Packet<?> rm = new SPacketUpdateBossInfo(SPacketUpdateBossInfo.Operation.REMOVE, boss);
        assertTrue(OutboundGuard.shouldDropLockedOutbound(add, self, false));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(add, self, true));
        assertTrue(OutboundGuard.shouldDropLockedOutbound(rm, self, false));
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
    public void normalGameplayPacketsAreNeverMatchedByTheInfoFilter() {
        // Title CLEAR + kick/disconnect must pass so reminders are cleared and kicks delivered.
        assertFalse(OutboundGuard.shouldDropLockedOutbound(new SPacketTitle(SPacketTitle.Type.CLEAR, null), self, false));
        assertFalse(OutboundGuard.shouldDropLockedOutbound(
                new SPacketDisconnect(new TextComponentString("bye")), self, false));
    }
}
