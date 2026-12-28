package io.github.codfish789.unilogin.core.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.protocol.Protocol;

import org.junit.jupiter.api.Test;

/** UX_STANDARD.md pure policy: GUI heading/attempts/deadline, reminders, logout chat, isolation. */
class UxPolicyTest {
    @Test
    void guiHeadingAndAttemptsFollowForm() {
        assertEquals("unilogin.gui.title.register", ClientViewPolicy.headingKey(Protocol.FORM_REGISTER));
        assertEquals("unilogin.gui.title.login", ClientViewPolicy.headingKey(Protocol.FORM_LOGIN));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 3));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 1));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 0));
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 3),
                "Register failures share the maxFailuresPerConnection budget (3rd counted failure kicks)");
        assertTrue(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 0));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 0xFF), "0xFF/unknown hides attempts");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 0xFF),
                "0xFF/unknown hides attempts on Register too");
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, -1));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, -1));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_LOGIN, 255));
        assertFalse(ClientViewPolicy.showAttempts(Protocol.FORM_REGISTER, 255));
    }

    @Test
    void deadlineNeverResetsOnRotationAndNeverExtends() {
        long now = 1_000_000L;
        // First Challenge: adopt now + remaining (deadline was 0 / expired).
        long d1 = ClientViewPolicy.adoptOrClampDeadline(0L, now, 60);
        assertEquals(now + 60_000L, d1);
        // Rotated Challenge a second later with remaining 59: clamps earlier, never extends.
        long d2 = ClientViewPolicy.adoptOrClampDeadline(d1, now + 1_000L, 59);
        assertEquals(now + 60_000L, d2);
        // A drifted server snapshot pulls the deadline earlier (monotonic clamp).
        long d3 = ClientViewPolicy.adoptOrClampDeadline(d2, now + 2_000L, 30);
        assertEquals(now + 32_000L, d3);
        // A rogue snapshot claiming more remaining time cannot extend the live deadline.
        long d4 = ClientViewPolicy.adoptOrClampDeadline(d3, now + 3_000L, 60);
        assertEquals(d3, d4);
        // Expired / cleared deadline (new episode after auth or REAUTH) adopts the fresh snapshot.
        long d5 = ClientViewPolicy.adoptOrClampDeadline(0L, now + 100_000L, 60);
        assertEquals(now + 160_000L, d5);
        long d6 = ClientViewPolicy.adoptOrClampDeadline(now - 5_000L, now, 60);
        assertEquals(now + 60_000L, d6);
    }

    @Test
    void chatGuideKeyHonoursRegisterForm() {
        assertEquals("unilogin.chat.guide.register",
                ClientViewPolicy.chatGuideKey(true, true), "REGISTER form always guides /register, even on CHAT switch");
        assertEquals("unilogin.chat.guide.register", ClientViewPolicy.chatGuideKey(false, true));
        assertEquals("unilogin.chat.guide.chatMode", ClientViewPolicy.chatGuideKey(true, false));
        assertEquals("unilogin.chat.guide.login", ClientViewPolicy.chatGuideKey(false, false));
        assertEquals("unilogin.chat.login.success", ClientViewPolicy.authSuccessChatKey(false));
        assertEquals("unilogin.chat.register.success", ClientViewPolicy.authSuccessChatKey(true));
    }

    @Test
    void reminderDisplayAndIntervalPolicy() {
        assertTrue(ClientViewPolicy.reminderEnabled(10));
        assertFalse(ClientViewPolicy.reminderEnabled(0));
        assertFalse(ClientViewPolicy.reminderEnabled(-1));
        assertTrue(ClientViewPolicy.reminderUsesTitle("title"));
        assertTrue(ClientViewPolicy.reminderUsesTitle(null));
        assertTrue(ClientViewPolicy.reminderUsesTitle("bogus"), "invalid display falls back to title");
        assertFalse(ClientViewPolicy.reminderUsesTitle("chat"));
        assertFalse(ClientViewPolicy.reminderUsesTitle("  CHAT  "));
        assertTrue(ClientViewPolicy.persistentTitleEnabled("title", 10));
        assertTrue(ClientViewPolicy.persistentTitleEnabled(null, 10));
        assertFalse(ClientViewPolicy.persistentTitleEnabled("title", 0), "interval=0 keeps only the first guide");
        assertFalse(ClientViewPolicy.persistentTitleEnabled("chat", 10));
        // ReminderStyle agrees with the policy and the gradient/remaining-time math is in range.
        assertTrue(ReminderStyle.persistentTitleEnabled("title", 10));
        assertFalse(ReminderStyle.persistentTitleEnabled("chat", 10));
        assertEquals(ReminderStyle.gradientRgb(0, 4), ReminderStyle.gradientRgb(-3, 4));
        assertEquals(ReminderStyle.gradientRgb(3, 4), ReminderStyle.gradientRgb(99, 4));
        assertEquals(ReminderStyle.TITLE_STAY_TICKS, 1_000_000);
        assertTrue(ReminderStyle.SUBTITLE_REFRESH_MS == 1000L);
        assertEquals(60, ReminderStyle.remainingSeconds(60_000L, 0L));
        assertEquals(1, ReminderStyle.remainingSeconds(1L, 0L), "ceil");
        assertEquals(1, ReminderStyle.remainingSeconds(-500L, 0L), "never below 1");
    }

    @Test
    void logoutChatVariesByClientAndMode() {
        assertEquals(ClientViewPolicy.LogoutChat.NONE, ClientViewPolicy.logoutChat(true, true),
                "GUI mode: reopen GUI without chat line");
        assertEquals(ClientViewPolicy.LogoutChat.WINDOW_BUTTON, ClientViewPolicy.logoutChat(true, false),
                "CHAT mode: one line + clickable [Window login]");
        assertEquals(ClientViewPolicy.LogoutChat.COMMAND_HINT, ClientViewPolicy.logoutChat(false, false),
                "vanilla client: one line + /login usage hint");
        assertEquals(ClientViewPolicy.LogoutChat.COMMAND_HINT, ClientViewPolicy.logoutChat(false, true));
    }

    @Test
    void interactionLockOnlyWhileChallengePending() {
        assertTrue(ClientViewPolicy.interactionLocked(true, false, false, false));
        assertFalse(ClientViewPolicy.interactionLocked(false, false, false, false),
                "no accepted Challenge (exempt/auto-login/other server/singleplayer) => never locked");
        assertFalse(ClientViewPolicy.interactionLocked(true, true, false, false), "authenticated unlocks");
        assertFalse(ClientViewPolicy.interactionLocked(true, false, true, false), "incompatible/kicked unlocks");
        assertFalse(ClientViewPolicy.interactionLocked(true, false, false, true));
    }

    @Test
    void isolationPolicyModesAndSpots() {
        assertEquals("void", IsolationPolicy.DEFAULT_MODE, "2026-12-25 default isolation is void");
        assertEquals("void", IsolationPolicy.normalizeMode(null));
        assertEquals("void", IsolationPolicy.normalizeMode("moon"), "invalid value falls back to default void");
        assertEquals("void", IsolationPolicy.normalizeMode("  VOID "));
        assertEquals("lockdown", IsolationPolicy.normalizeMode("  LOCKDOWN "), "explicit legacy lockdown kept");
        assertTrue(IsolationPolicy.isValidMode("Lockdown"));
        // isValidMode trims: explicit valid values only
        assertTrue(IsolationPolicy.isValidMode(" void "));
        assertTrue(IsolationPolicy.isValidMode("lockdown"));
        assertFalse(IsolationPolicy.isValidMode("moon"));
        assertFalse(IsolationPolicy.isValidMode(null));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", true, false),
                "safeSpawn enabled => void unsupported, fall back to lockdown");
        assertEquals("lockdown", IsolationPolicy.effectiveMode("void", false, true),
                "inventoryBackup enabled => void unsupported, fall back to lockdown");
        assertEquals("void", IsolationPolicy.effectiveMode("void", false, false));
        assertEquals("lockdown", IsolationPolicy.effectiveMode("lockdown", false, false));
        assertEquals("void", IsolationPolicy.effectiveMode(null, false, false), "missing mode -> default void");
        assertEquals("void", IsolationPolicy.effectiveMode("moon", false, false), "invalid mode -> default void");

        UUID a = UUID.fromString("11111111-2222-3333-4444-555555555555");
        UUID b = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        IsolationPolicy.VoidSpot sa = IsolationPolicy.voidSpot(a);
        IsolationPolicy.VoidSpot sb = IsolationPolicy.voidSpot(b);
        assertEquals(sa.x(), IsolationPolicy.voidSpot(a).x(), "deterministic per UUID");
        assertEquals(sa.z(), IsolationPolicy.voidSpot(a).z());
        assertTrue(Math.abs(sa.x() - sb.x()) >= 512 || Math.abs(sa.z() - sb.z()) >= 512,
                "different UUID grid cells are at least 512 blocks apart");
        assertEquals(100.0, sa.y());

        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension(null));
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("unilogin:void"),
                "the void is never a valid return dimension");
        assertEquals("minecraft:overworld", IsolationPolicy.returnDimension("bad id; drop"));
        assertEquals("minecraft:the_nether", IsolationPolicy.returnDimension("minecraft:the_nether"));
        assertTrue(IsolationPolicy.isVoidDimension("unilogin:void"));
        assertFalse(IsolationPolicy.isVoidDimension("minecraft:overworld"));

        // 2026-12-25 hard freeze helpers: only look-only packets stay allowed; any position drift
        // beyond 1e-4 in the void is a snap-back candidate. Pre-void outbound filter gate.
        assertTrue(IsolationPolicy.movementFrozen(true, true));
        assertFalse(IsolationPolicy.movementFrozen(false, true));
        assertFalse(IsolationPolicy.movementFrozen(true, false));
        assertEquals(1e-4, IsolationPolicy.VOID_MOVE_EPSILON, 0.0);
        assertFalse(IsolationPolicy.movedBeyond(0.5, 64.0, 0.5, 0.5, 64.0, 0.5, 1e-4));
        assertTrue(IsolationPolicy.movedBeyond(0.5002, 64.0, 0.5, 0.5, 64.0, 0.5, 1e-4));
        assertTrue(IsolationPolicy.movedBeyond(0.5, 64.0002, 0.5, 0.5, 64.0, 0.5, 1e-4));
        assertTrue(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, false, false, true, false),
                "locked pre-void player with loaded datapack void => outbound world-data filter ON");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(false, true, true, false, false, false, false, true, false),
                "explicit lockdown never filters");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, false, true, false, false, false, false, true, false),
                "void dimension missing -> lockdown fallback, no filter");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, true, false, false, true, true),
                "already inside void => filter OFF");
        assertFalse(IsolationPolicy.shouldFilterPreVoidOutbound(true, true, true, false, false, true, false, true, false),
                "returning from void => filter OFF");
        assertTrue(IsolationPolicy.allowLockedTravel("unilogin:void", "minecraft:overworld"));
        assertTrue(IsolationPolicy.allowLockedTravel("minecraft:overworld", "unilogin:void"));
        assertFalse(IsolationPolicy.allowLockedTravel("minecraft:overworld", "minecraft:the_nether"));
    }
}
