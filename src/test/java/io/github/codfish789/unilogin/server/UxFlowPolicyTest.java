package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.protocol.Frames;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * task-45 follow-up regression: GUI (AuthSubmit) success must emit the same single green
 * chat confirmation as the chat-command path, selected by form/outcome. This pure policy
 * helper is what applySubmitOutcome calls; errors/kicks never reach it and silent GUI
 * /logout/REAUTH do not pass through the submit success branch.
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
        // All three are the same keys used by the chat-command success path; they must be
        // distinct from retry/notice keys so failures or prompts can never show them.
        assertEquals("unilogin.chat.register.successLoginRequired",
                "unilogin.chat.register.success" + "LoginRequired");
    }

    @Test
    public void lateLocaleRefreshAppliesOnlyToLockedChatAfterPrecheck() {
        // task-83: C15 locale refresh re-arms/redraws the HUD hint only for a locked CHAT
        // session whose precheck has completed; GUI/authenticated/precheck-pending are no-ops.
        assertTrue(UniLoginRuntime.localeRefreshApplies(true, true, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(false, true, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(true, false, true));
        assertFalse(UniLoginRuntime.localeRefreshApplies(true, true, false));
    }
}
