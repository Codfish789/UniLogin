package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.config.UniLoginConfig;
import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * Regression tests for the P0 "instant Login timed out" race on first join (originally
 * seen with the old 120s default; the 1.7.10-Forge default is now 60s).
 *
 * <p>Root cause: {@code onPlayerJoin} registered the session before the async precheck
 * completed, leaving {@code authDeadline == 0}; the very next server tick ran
 * {@code tickLocked}, saw {@code now >= 0} and kicked the player before any Challenge was
 * sent. Fix: deadlines are initialised synchronously at join, a {@code precheckDone} flag
 * gates the locked-state tick, and only the join-based auth window is enforced while the
 * precheck is pending. These tests exercise the exact per-tick decision function.</p>
 */
public class AuthSessionPrecheckTest {

    private static final long JOIN = 1_000_000L;
    private static final int TIMEOUT_SECONDS = 60; // mirrors the 1.7.10-Forge default

    private static UniLoginConfig config() {
        UniLoginConfig cfg = new UniLoginConfig();
        cfg.protocol.authTimeoutSeconds = TIMEOUT_SECONDS;
        return cfg;
    }

    @Test
    public void pendingPrecheckIsNeverKickedByZeroDeadline() {
        UniLoginConfig cfg = config();
        AuthSession s = new AuthSession(UUID.randomUUID(), "Steve");
        // Fresh session (the old bug precondition): deadline is 0 until initialised.
        assertEquals(0L, s.authDeadline);
        assertFalse(s.precheckDone);
        // Old tickLocked logic compared now >= 0 and kicked immediately. The new decision
        // helper must skip the locked tick for a pending precheck even with deadline 0.
        assertEquals(0, UniLoginRuntime.lockedTickAction(s, JOIN));
        assertEquals(0, UniLoginRuntime.lockedTickAction(s, JOIN + 1));

        // onPlayerJoin now synchronously sets both deadlines before submitting precheck.
        UniLoginRuntime.initJoinDeadlines(s, JOIN, cfg);
        assertEquals(JOIN + TIMEOUT_SECONDS * 1000L, s.authDeadline);
        assertEquals(JOIN + cfg.protocol.noClientGraceTicks * 50L, s.graceDeadline);
        assertNotEquals(0L, s.graceDeadline);

        // While precheck is pending, ticks before the join-based deadline must NOT kick
        // (this is the regression: previously the first tick kicked with "Login timed out").
        assertEquals(0, UniLoginRuntime.lockedTickAction(s, JOIN + 1));
        assertEquals(0, UniLoginRuntime.lockedTickAction(s, JOIN + 50_000L));
        assertEquals(0, UniLoginRuntime.lockedTickAction(s, s.authDeadline - 1));

        // A precheck that never finishes must still time out, measured from join, not hang.
        assertEquals(1, UniLoginRuntime.lockedTickAction(s, s.authDeadline));
        assertEquals(1, UniLoginRuntime.lockedTickAction(s, s.authDeadline + 5_000L));
        // ... and the auth state is still locked while precheck is pending.
        assertEquals(AuthState.UNAUTHENTICATED, s.state);
    }

    @Test
    public void afterPrecheckNormalLockedTickAndTimeoutApply() {
        UniLoginConfig cfg = config();
        AuthSession s = new AuthSession(UUID.randomUUID(), "Alex");
        UniLoginRuntime.initJoinDeadlines(s, JOIN, cfg);
        s.precheckDone = true; // applyPrecheck ran and initialised the episode
        s.state = AuthState.UNAUTHENTICATED;

        // Deadline is preserved from join (applyPrecheck no longer extends the window).
        assertEquals(JOIN + TIMEOUT_SECONDS * 1000L, s.authDeadline);
        // Before the deadline the locked-state tick runs (protection/challenge/rotation).
        assertEquals(2, UniLoginRuntime.lockedTickAction(s, JOIN + 10));
        assertEquals(2, UniLoginRuntime.lockedTickAction(s, s.authDeadline - 1));
        // Reaching the deadline from join still times out normally.
        assertEquals(1, UniLoginRuntime.lockedTickAction(s, s.authDeadline));
        assertEquals(1, UniLoginRuntime.lockedTickAction(s, s.authDeadline + 1));
    }

    @Test
    public void accountIdIsBoundAfterRegisterOrLoginOutcome() {
        // Defect E regression: after a fresh registration/login in the same connection the
        // session must learn its DB row id; otherwise /changepassword, /unregister and
        // /logout's DB update look up id 0 -> ERR_NOT_REGISTERED.
        AuthSession s = new AuthSession(UUID.randomUUID(), "NewUser");
        assertEquals(0L, s.accountId);
        assertFalse(s.accountExists);
        s.bindAccount(42L);
        assertEquals(42L, s.accountId);
        assertTrue(s.accountExists);
        s.bindAccount(0L); // an outcome without an id must not erase a known id
        assertEquals(42L, s.accountId);
    }

    @Test
    public void exemptAuthenticatedAndClosedSessionsAreSkippedAndFailClosed() {
        UniLoginConfig cfg = config();
        // exempt (online-mode sleep / singleplayer / LAN): never ticked, never timed out
        AuthSession exempt = new AuthSession(UUID.randomUUID(), "Host");
        exempt.exempt = true;
        exempt.state = AuthState.EXEMPT;
        assertEquals(0, UniLoginRuntime.lockedTickAction(exempt, JOIN + 999_999L));
        // authenticated: no locked-state tick, no timeout kick
        AuthSession auth = new AuthSession(UUID.randomUUID(), "Steve");
        UniLoginRuntime.initJoinDeadlines(auth, JOIN, cfg);
        auth.precheckDone = true;
        auth.state = AuthState.AUTHENTICATED;
        assertEquals(0, UniLoginRuntime.lockedTickAction(auth, JOIN + 999_999L));
        // precheck failure path: applyPrecheck sets precheckDone then kick() closes the
        // session and removes it; a closed session is never ticked and never authenticated
        AuthSession failed = new AuthSession(UUID.randomUUID(), "Ghost");
        UniLoginRuntime.initJoinDeadlines(failed, JOIN, cfg);
        failed.precheckDone = true;
        failed.closed = true; // what kick() does on KICK_STORAGE / KICK_* precheck outcomes
        failed.state = AuthState.UNAUTHENTICATED;
        assertEquals(0, UniLoginRuntime.lockedTickAction(failed, JOIN + 1));
        assertFalse(failed.isUsable());
        assertTrue(failed.isLocked());
        assertEquals(AuthState.UNAUTHENTICATED, failed.state);
    }
}
