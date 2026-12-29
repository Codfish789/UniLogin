package io.github.codfish789.unilogin.core.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoginExemptionPolicyTest {
    @Test
    void integratedOnlineModeDoesNotEstablishPremiumIdentity() {
        assertFalse(LoginExemptionPolicy.onlineModeVerifiesIdentity(false, true, true));
        assertFalse(LoginExemptionPolicy.onlineModeVerifiesIdentity(true, false, true));
        assertFalse(LoginExemptionPolicy.onlineModeVerifiesIdentity(true, true, false));
        assertTrue(LoginExemptionPolicy.onlineModeVerifiesIdentity(true, true, true));
    }

    @Test
    void dedicatedServersIgnoreLanSettings() {
        assertTrue(LoginExemptionPolicy.isExempt(true, true, false, true, true, false, false));
        assertFalse(LoginExemptionPolicy.isExempt(true, true, true, true, false, true, true));
        assertFalse(LoginExemptionPolicy.isExempt(true, false, false, false, false, true, true));
    }

    @Test
    void unpublishedWorldAndLanWithoutAuthStayExempt() {
        assertTrue(LoginExemptionPolicy.isExempt(false, false, false, false, true, false, true));
        assertTrue(LoginExemptionPolicy.isExempt(false, true, true, false, true, false, false));
        assertTrue(LoginExemptionPolicy.isExempt(false, true, true, true, false, false, false));
    }

    @Test
    void publishedWorldProtectsGuestsEvenWhenReportingOnlineMode() {
        assertFalse(LoginExemptionPolicy.isExempt(false, true, false, true, true, true, false));
        assertFalse(LoginExemptionPolicy.isExempt(false, false, false, true, true, true, false));
    }

    @Test
    void onlyTheServerOwnerCanUseHostBypass() {
        assertTrue(LoginExemptionPolicy.isExempt(false, true, false, true, true, true, true));
        assertFalse(LoginExemptionPolicy.isExempt(false, true, false, true, true, false, true));
        assertFalse(LoginExemptionPolicy.isExempt(false, true, false, true, true, true, false));
    }
}
