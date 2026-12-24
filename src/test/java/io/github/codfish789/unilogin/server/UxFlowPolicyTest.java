package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * UX_STANDARD 2/3 follow-up (1.7.10 ruling c19aaa1/fab25615): GUI (AuthSubmit) success must
 * emit the same single green chat confirmation as the chat-command path, selected by
 * action/outcome. This pure policy helper is what {@code applySubmitOutcome} calls only in
 * the real-success branch ({@code out.code==OK && out.method!=null}), after
 * finalizeSuccess/audits; failure paths, errors, kicks, bans, non-auto-login prompts,
 * silent GUI /logout and chat-command paths never reach that call.
 */
public class UxFlowPolicyTest {

    @Test
    public void guiSubmitSuccessSelectsMatchingGreenChatConfirmation() {
        assertEquals("unilogin.chat.login.success",
                UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_LOGIN, false));
        assertEquals("unilogin.chat.login.success",
                UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_LOGIN, true));
        assertEquals("unilogin.chat.register.success",
                UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_REGISTER, true));
        assertEquals("unilogin.chat.bindpassword.success",
                UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_REGISTER, false));
    }

    @Test
    public void nonSubmitOrReauthActionsNeverEmitASuccessConfirmation() {
        // REAUTH / auto-login / force / command actions use action 0 and are handled elsewhere;
        // returning null guarantees no accidental green line on those paths.
        assertNull(UniLoginRuntime.submitSuccessChatKey(0, true));
        assertNull(UniLoginRuntime.submitSuccessChatKey(0, false));
        assertNull(UniLoginRuntime.submitSuccessChatKey(3, true));
        assertNull(UniLoginRuntime.submitSuccessChatKey(-1, false));
    }

    @Test
    public void successKeysAreDistinctAndNeverFailureOrPromptKeys() {
        String login = UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_LOGIN, false);
        String register = UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_REGISTER, true);
        String bind = UniLoginRuntime.submitSuccessChatKey(Frames.ACTION_REGISTER, false);
        HashSet<String> unique = new HashSet<String>(Arrays.asList(login, register, bind));
        assertEquals("three distinct success confirmation keys", 3, unique.size());
        for (String key : unique) {
            assertNotNull(key);
            assertTrue("success key must be in chat namespace: " + key, key.startsWith("unilogin.chat."));
            assertFalse("success key must not be a failure/notice key: " + key, key.startsWith("unilogin.error."));
            assertFalse("must not be the register-only prompt: " + key,
                    "unilogin.chat.register.successLoginRequired".equals(key));
        }
        // Every success key must differ from every failure/notice key that must never be
        // accompanied by a green success confirmation.
        for (String forbidden : new String[]{"unilogin.chat.register.successLoginRequired",
                "unilogin.chat.guide.register", "unilogin.chat.guide.login",
                "unilogin.chat.guide.chatMode", "unilogin.error.invalid_password",
                "unilogin.error.rate_limited", "unilogin.kick.tooManyAttempts"}) {
            assertFalse("success key collides with " + forbidden, unique.contains(forbidden));
        }
    }

    @Test
    public void lateLocaleTrioRefreshAppliesOnlyToShownLockedChatTitleMode() {
        // Retrofit 2026-12-25: late ClientSettings/locale re-sends title+subtitle+actionbar
        // only for an unauthenticated CHAT session whose precheck completed AND whose
        // persistent title is actually shown under title mode. GUI / authenticated /
        // precheck-pending / display=chat / interval=0 / title-not-shown are all no-ops.
        assertTrue(UniLoginRuntime.localeRefreshApplies(true, true, true, true, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(false, true, true, true, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(true, false, true, true, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(true, true, false, true, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(true, true, true, false, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(true, true, true, true, false));
    }
}
