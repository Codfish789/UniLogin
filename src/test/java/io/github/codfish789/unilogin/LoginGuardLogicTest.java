package io.github.codfish789.unilogin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import io.github.codfish789.unilogin.core.ApiBridge;
import io.github.codfish789.unilogin.core.LoginGuardLogic;
import io.github.codfish789.unilogin.core.LoginGuardLogic.Candidate;

import org.junit.jupiter.api.Test;

/**
 * Pure unit tests for the pre-Play anti-impersonation decision logic used by the NeoForge Mixin
 * ({@code ServerLoginPacketListenerImpl.handleAcceptedLogin} HEAD) and the PlayerLoggedInEvent
 * fallback. No Minecraft classes required.
 */
class LoginGuardLogicTest {
    private static final UUID DUP = ApiBridge.offlineUuid("DupTarget");
    private static final UUID OTHER = ApiBridge.offlineUuid("OtherUser");

    @Test
    void effectiveUuidKeepsPremiumUuidAndDerivesOfflineUuidWhenMissing() {
        UUID premium = UUID.randomUUID();
        assertEquals(premium, LoginGuardLogic.effectiveUuid(premium, "AnyName"));
        assertEquals(DUP, LoginGuardLogic.effectiveUuid(null, "DupTarget"));
        assertEquals(ApiBridge.offlineUuid("DupTarget"),
                LoginGuardLogic.effectiveUuid(null, "DupTarget"), "same OfflinePlayer UUID as vanilla");
    }

    @Test
    void findConflictMatchesSameUuidOrCaseInsensitiveUsername() {
        Candidate onlineDup = new Candidate(DUP, "DupTarget", true);
        Candidate onlineOther = new Candidate(OTHER, "OtherUser", true);
        java.util.List<Candidate> online = Arrays.asList(onlineDup, onlineOther);

        // exact same UUID, even under a different display name (online-mode rename)
        Candidate byUuid = LoginGuardLogic.findConflict(online, DUP, "DupRenamed");
        assertEquals(DUP, byUuid.uuid);

        // case-insensitive username collision with a different UUID (offline-mode variant)
        Candidate byName = LoginGuardLogic.findConflict(online, UUID.randomUUID(), "duptarget");
        assertEquals(DUP, byName.uuid);

        // unrelated identity is allowed
        assertNull(LoginGuardLogic.findConflict(online, UUID.randomUUID(), "NewPlayer"));
        // null / empty / missing inputs never block
        assertNull(LoginGuardLogic.findConflict(Collections.emptyList(), DUP, "DupTarget"));
        assertNull(LoginGuardLogic.findConflict(null, DUP, "DupTarget"));
        assertNull(LoginGuardLogic.findConflict(online, null, "DupTarget"));
        assertNull(LoginGuardLogic.findConflict(online, DUP, null));
        assertNull(LoginGuardLogic.findConflict(online, DUP, ""));
    }

    @Test
    void closedSessionsNeverBlockReconnect() {
        Candidate closedDup = new Candidate(DUP, "DupTarget", false);
        Candidate closedOther = new Candidate(OTHER, "OtherUser", false);
        java.util.List<Candidate> closed = Arrays.asList(closedDup, closedOther);
        assertNull(LoginGuardLogic.findConflict(closed, DUP, "DupTarget"));
        assertNull(LoginGuardLogic.findConflict(closed, UUID.randomUUID(), "duptarget"));
    }

    @Test
    void sameUuidHitWinsOverUsernameHit() {
        Candidate sameName = new Candidate(OTHER, "duptarget", true);
        Candidate sameUuid = new Candidate(DUP, "DupTarget", true);
        Candidate hit = LoginGuardLogic.findConflict(Arrays.asList(sameName, sameUuid), DUP, "DupTarget");
        assertEquals(DUP, hit.uuid, "same-UUID session is the authoritative conflict");
    }
}
