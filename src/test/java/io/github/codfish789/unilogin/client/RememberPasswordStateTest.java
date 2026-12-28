package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ResultCode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ClientState pending remember lifecycle: request-bound save/clear rules and no auto-login. */
class RememberPasswordStateTest {
    @TempDir
    Path tmp;

    private Path file;

    @BeforeEach
    void setUp() throws Exception {
        file = tmp.resolve("config/unilogin/client.json");
        Files.createDirectories(file.getParent());
        Files.write(file, "{\"configVersion\":1,\"lastUiMode\":\"AUTO\",\"keybind\":\"NONE\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.setFileForTests(file);
        ClientConfig.load();
        ClientState.reset();
    }

    @AfterEach
    void tearDown() throws Exception {
        ClientState.reset();
        ClientConfig.clearFileForTests();
    }

    private static void seedPending(boolean remember, String server, String username, String password, long pendingId) {
        ClientState.pendingRemember = remember;
        ClientState.pendingServer = server;
        ClientState.pendingUsername = username;
        ClientState.pendingPassword = password;
        ClientState.pendingId = pendingId;
        ClientState.pendingSince = System.currentTimeMillis();
        ClientState.phase = ClientState.Phase.SUBMITTING;
        ClientState.form = Protocol.FORM_LOGIN;
        ClientState.errorKey = null;
        ClientState.remainingAttempts = 3;
    }

    private static void result(int action, long rid, int code, int authMethod) throws Exception {
        Method m = ClientState.class.getDeclaredMethod("onAuthResult", Messages.AuthResult.class);
        m.setAccessible(true);
        try {
            m.invoke(null, new Messages.AuthResult(action, rid, code, 3, 0L, 0L, authMethod));
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw e;
        }
    }

    private static void assertPendingCleared() {
        assertFalse(ClientState.pendingRemember, "pendingRemember cleared");
        assertNull(ClientState.pendingPassword, "pendingPassword reference cleared");
        assertNull(ClientState.pendingServer, "pendingServer cleared");
        assertNull(ClientState.pendingUsername, "pendingUsername cleared");
    }

    @Test
    void checkedSuccessfulGuiLoginSavesRecordAndClearsPending() throws Exception {
        seedPending(true, "play.example.com", "Steve", "P@ssw0rd!", 777L);
        result(Protocol.ACTION_LOGIN, 777L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("PLAY.EXAMPLE.COM", "steve"));
        assertPendingCleared();
        assertTrue(Files.readAllBytes(file).length > 0);
        String raw = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertFalse(raw.contains("P@ssw0rd!"), "client.json never contains the plaintext password");
        assertEquals(ClientState.Phase.AUTHENTICATED, ClientState.phase, "remember only fills; success still auths");
    }

    @Test
    void uncheckedSuccessfulGuiLoginOnlyForgetsMatchingRecord() throws Exception {
        ClientConfig.rememberLogin("other.example.com", "Alex", "other-pass");
        seedPending(false, "play.example.com", "Steve", "P@ssw0rd!", 778L);
        result(Protocol.ACTION_LOGIN, 778L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("other-pass", ClientConfig.rememberedPasswordFor("other.example.com", "Alex"),
                "non-matching saved record is preserved");
        assertPendingCleared();

        ClientConfig.rememberLogin("play.example.com", "Steve", "old-pass");
        seedPending(false, "play.example.com", "Steve", "new-pass", 779L);
        result(Protocol.ACTION_LOGIN, 779L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "unchecked success forgets the matching old record");
        assertPendingCleared();
    }

    @Test
    void invalidPasswordForgetsMatchingRecordRegardlessOfCheckbox() throws Exception {
        ClientConfig.rememberLogin("other.example.com", "Alex", "other-pass");
        seedPending(true, "play.example.com", "Steve", "wrong-pass", 780L);
        result(Protocol.ACTION_LOGIN, 780L, ResultCode.ERR_INVALID_PASSWORD, Protocol.AUTH_METHOD_PASSWORD);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("other-pass", ClientConfig.rememberedPasswordFor("other.example.com", "Alex"),
                "invalid-password clears only the matching record");
        assertPendingCleared();

        ClientConfig.rememberLogin("play.example.com", "Steve", "old-pass");
        seedPending(false, "play.example.com", "Steve", "wrong-pass", 781L);
        result(Protocol.ACTION_LOGIN, 781L, ResultCode.ERR_INVALID_PASSWORD, Protocol.AUTH_METHOD_PASSWORD);
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "unchecked invalid-password also clears the matching record");
        assertPendingCleared();
    }

    @Test
    void otherErrorsRegisterAndChatSuccessNeverChangeTheSavedRecord() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "saved-pass");
        seedPending(true, "play.example.com", "Steve", "next-pass", 782L);
        result(Protocol.ACTION_LOGIN, 782L, ResultCode.ERR_NOT_REGISTERED, Protocol.AUTH_METHOD_PASSWORD);
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "non-invalid-password errors leave the saved record untouched");
        assertPendingCleared();

        // Register-only success (authMethod 0) is not a GUI LOGIN remember source.
        seedPending(false, "play.example.com", "Steve", "register-pass", 783L);
        ClientState.pendingServer = null;
        ClientState.pendingUsername = null;
        ClientState.pendingPassword = null;
        result(Protocol.ACTION_REGISTER, 783L, 0, 0);
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertPendingCleared();

        // Proactive/chat OK (requestId=0) must never consume stale pending remember data.
        seedPending(true, "play.example.com", "Steve", "chat-pass", 0L);
        result(0, 0L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "requestId==0 activeOk does not save/clear remember data");
        assertPendingCleared();
    }

    @Test
    void staleOrMismatchedRequestIdCannotUsePendingRememberData() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "saved-pass");
        seedPending(true, "play.example.com", "Steve", "new-pass", 800L);
        result(Protocol.ACTION_LOGIN, 999L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "stale result must not save new pending password");
        assertEquals("new-pass", ClientState.pendingPassword, "stale result leaves the in-flight pending intact");
        assertEquals(800L, ClientState.pendingId, "stale result leaves pendingId intact");
        result(Protocol.ACTION_LOGIN, 800L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertEquals("new-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertPendingCleared();
    }

    @Test
    void resetClearsPendingButKeepsSavedRecordAndUnsavedRememberDoesNotAutoSubmit() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "saved-pass");
        seedPending(true, "play.example.com", "Steve", "pending-pass", 801L);
        ClientState.reset();
        assertPendingCleared();
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "disconnect/reset never deletes the saved record");
        assertEquals(0L, ClientState.pendingId);
        assertFalse(ClientState.isPending());
    }

    @Test
    void sessionUsernameWinsForRememberKeyWhileProfileRemainsAuthIdentity() throws Exception {
        assertEquals("SessionUser", ClientState.rememberUsernameFor("SessionUser", "ProfileUser"));
        assertEquals("ProfileUser", ClientState.rememberUsernameFor("", "ProfileUser"));
        assertEquals("ProfileUser", ClientState.rememberUsernameFor(null, "ProfileUser"));
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/client/ClientState.java")), StandardCharsets.UTF_8);
        String compact = src.replaceAll("\\s+", " ");
        assertTrue(compact.contains("String rememberUser = ClientConfig.currentUsername(); "
                        + "pendingUsername = rememberUsernameFor(rememberUser, username);"),
                "pending remember server/username are snapshotted with session username first");
        assertTrue(compact.contains("challenge.nonce, requestId, action, username, pw)"),
                "AuthSubmit keeps the player profile username as protocol identity");
        assertFalse(compact.contains("pendingUsername = username.isEmpty() ? ClientConfig.currentUsername() : username"),
                "profile-first remember key removed");
    }
@Test
    void successWithInvalidAuthMethodNeverTouchesSavedRecord() throws Exception {
        ClientConfig.rememberLogin("play.example.com", "Steve", "saved-pass");
        seedPending(true, "play.example.com", "Steve", "new-pass", 900L);
        result(Protocol.ACTION_LOGIN, 900L, 0, 99);
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "invalid authMethod must not overwrite the saved record");
        assertPendingCleared();
        seedPending(false, "play.example.com", "Steve", "new-pass", 901L);
        result(Protocol.ACTION_LOGIN, 901L, 0, 0);
        assertEquals("saved-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "invalid authMethod must not clear the saved record");
        assertPendingCleared();
        seedPending(true, "play.example.com", "Steve", "new-pass", 902L);
        result(Protocol.ACTION_LOGIN, 902L, 0, Protocol.AUTH_METHOD_PASSWORD);
        assertEquals("new-pass", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "real success still saves");
    }
}
