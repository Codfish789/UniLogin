package io.github.codfish789.unilogin.core.client;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Register must show the shared remaining-attempts counter in the GUI status line. */
class RegisterAttemptsUiTest {
    @Test
    void registerStatusLineShowsAttemptsWithoutLoginOnlyGuard() throws Exception {
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
        String compact = src.replaceAll("\\s+", " ");
        assertFalse(compact.contains("!this.registerForm && this.showAttempts"),
                "Register status line must not suppress attempts");
        assertFalse(compact.contains("!this.registerForm && ClientViewPolicy.showAttempts"),
                "Register status line must not suppress attempts (1.13.2)");
        assertFalse(compact.contains("this.registerForm && this.showAttempts"),
                "Attempts must not be shown only on Register");
        assertTrue(compact.contains("if (this.showAttempts)")
                        || compact.contains("if (ClientViewPolicy.showAttempts(ClientState.form, ClientState.remainingAttempts))"),
                "status line is gated only by showAttempts (real server count)");
        assertTrue(compact.contains("unilogin.gui.label.remainingAttempts"),
                "attempts label is rendered from the shared status line");
    }
}
