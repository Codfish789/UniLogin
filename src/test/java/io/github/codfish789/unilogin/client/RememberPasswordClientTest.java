package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.protocol.ResultCode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Client-only remember-password storage, pending-result lifecycle, layout and screen pins. */
class RememberPasswordClientTest {
    @TempDir
    Path tmp;

    private Path file;

    @BeforeEach
    void setUp() throws Exception {
        file = tmp.resolve("config/unilogin/client.json");
        Files.createDirectories(file.getParent());
        Files.write(file, ("{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\"}\n")
                .getBytes(StandardCharsets.UTF_8));
        ClientConfig.setFileForTesting(file);
        ClientConfig.load();
        ClientState.reset();
    }

    @AfterEach
    void tearDown() {
        ClientState.reset();
        ClientConfig.setFileForTesting(null);
    }

    private JsonObject json() throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    @Test
    void clientConfigStoresObfuscatedRecordAndPreservesOtherFields() throws Exception {
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"), "old 3-key file has no record");
        ClientConfig.rememberLogin("Play.Example.com", "Steve", "P@ssw0rd!");
        JsonObject o = json();
        assertEquals(1, o.get("configVersion").getAsInt());
        assertEquals("GUI", o.get("lastUiMode").getAsString());
        assertEquals("NONE", o.get("keybind").getAsString());
        assertEquals("play.example.com", o.get("rememberedServer").getAsString());
        assertEquals("Steve", o.get("rememberedUsername").getAsString());
        assertEquals("v1:uUakU45SmSCkgF+1+A==", o.get("rememberedPassword").getAsString());
        String raw = Files.readString(file);
        assertFalse(raw.contains("P@ssw0rd!"), "client.json must never contain the plaintext password");
        // reload and case-insensitive lookup
        ClientConfig.load();
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("PLAY.EXAMPLE.COM", "steve"));
        assertNull(ClientConfig.rememberedPasswordFor("other.example.com", "Steve"));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Alex"));
        // setUiMode re-save keeps remembered fields
        ClientConfig.setUiMode("CHAT");
        JsonObject o2 = json();
        assertEquals("CHAT", o2.get("lastUiMode").getAsString());
        assertEquals("v1:uUakU45SmSCkgF+1+A==", o2.get("rememberedPassword").getAsString());
        // forgetRememberedIfMatches only clears matching records
        ClientConfig.forgetRememberedIfMatches("other.example.com", "Steve");
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        ClientConfig.forgetRememberedIfMatches("PLAY.EXAMPLE.COM", "steve");
        JsonObject o3 = json();
        assertFalse(o3.has("rememberedServer") || o3.has("rememberedUsername") || o3.has("rememberedPassword"));
        assertEquals("CHAT", o3.get("lastUiMode").getAsString(), "forget keeps existing config fields");
        assertEquals("NONE", o3.get("keybind").getAsString());
        // forgetRemembered removes all 3 fields too
        ClientConfig.rememberLogin("local", "Alex", "hunter2");
        ClientConfig.forgetRemembered();
        assertFalse(json().has("rememberedServer") || json().has("rememberedUsername") || json().has("rememberedPassword"));
    }

    @Test
    void corruptRememberedFieldsAreIgnoredSafely() throws Exception {
        String raw = Files.readString(file).replace("\n}", ",\"rememberedServer\":\"local\",\"rememberedUsername\":\"Alex\",\"rememberedPassword\":\"v1:%%%bad%%%\"\n}");
        Files.write(file, raw.getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"), "invalid v1 payload decodes to null, never throws");
        // Non-string remembered fields are ignored as no record.
        Files.write(file, ("{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\",\"rememberedServer\":42,"
                + "\"rememberedUsername\":\"Alex\",\"rememberedPassword\":\"v1:x\"}\n").getBytes(StandardCharsets.UTF_8));
        ClientConfig.load();
        assertNull(ClientConfig.rememberedPasswordFor("local", "Alex"));
    }

    private static byte[] loginOk(long rid) {
        return ProtocolCodec.authResult(Protocol.ACTION_LOGIN, rid, ResultCode.OK, 0xFF, 0L, 0L, 1);
    }

    private static byte[] loginError(long rid, int code) {
        return ProtocolCodec.authResult(0, rid, code, 2, 0L, 0L, 0);
    }

    private void pending(boolean remember, String server, String user, String pw, long rid) {
        ClientState.phase = ClientState.Phase.GUI_OPEN;
        ClientState.pendingId = rid;
        ClientState.pendingRemember = remember;
        ClientState.pendingRememberServer = server;
        ClientState.pendingRememberUsername = user;
        ClientState.pendingRememberPassword = pw;
    }

    @Test
    void checkedLoginSuccessSavesOnlyMatchingUncheckedSuccessClears() {
        long rid = 0x1234L;
        pending(true, "play.example.com", "Steve", "P@ssw0rd!", rid);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginOk(rid));
        assertEquals("P@ssw0rd!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertNull(ClientState.pendingRememberServer, "pending remember cleared after accepted result");
        // Unchecked success only clears a matching record.
        ClientState.reset();
        ClientConfig.rememberLogin("other.example.com", "Steve", "OtherPass_1!");
        pending(false, "play.example.com", "Steve", "P@ssw0rd!", rid + 1);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginOk(rid + 1));
        assertEquals("OtherPass_1!", ClientConfig.rememberedPasswordFor("other.example.com", "Steve"),
                "unchecked login on another server must not delete the saved record");
        ClientState.reset();
        pending(false, "play.example.com", "Steve", "P@ssw0rd!", rid + 2);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginOk(rid + 2));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "unchecked success clears a matching saved record");
    }

    @Test
    void invalidPasswordClearsMatchingRecordRegardlessOfCheckbox() {
        long rid = 0x2000L;
        // checked=true but invalid password -> clear
        ClientConfig.rememberLogin("play.example.com", "Steve", "OldPass_123!");
        pending(true, "play.example.com", "Steve", "WrongPass_1!", rid);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginError(rid, ResultCode.ERR_INVALID_PASSWORD));
        assertNull(ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        // A record for another server is not touched.
        ClientConfig.rememberLogin("other.example.com", "Alex", "OtherPass_1!");
        pending(false, "play.example.com", "Alex", "WrongPass_2!", rid + 1);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginError(rid + 1, ResultCode.ERR_INVALID_PASSWORD));
        assertEquals("OtherPass_1!", ClientConfig.rememberedPasswordFor("other.example.com", "Alex"));
    }

    @Test
    void otherErrorsRegisterAndChatLoginsNeverTouchRememberedRecord() {
        long rid = 0x3000L;
        ClientConfig.rememberLogin("play.example.com", "Steve", "SavedPass_1!");
        // Other error (rate limited) with checked pending: record unchanged, pending cleared.
        pending(true, "play.example.com", "Steve", "NewPass_123!", rid);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginError(rid, ResultCode.ERR_RATE_LIMITED));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertNull(ClientState.pendingRememberServer);
        // Register OK (no pending remember fields) does not touch the record.
        ClientState.reset();
        ClientState.phase = ClientState.Phase.GUI_OPEN;
        ClientState.pendingId = rid + 1;
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT,
                ProtocolCodec.authResult(Protocol.ACTION_REGISTER, rid + 1, ResultCode.OK, 0xFF, 0L, 0L, 1));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        // Chat proactive OK (requestId=0) does not touch the record.
        ClientState.reset();
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT,
                ProtocolCodec.authResult(0, 0L, ResultCode.OK, 0xFF, 0L, 0L, 1));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        // Stale/mismatched requestId is rejected and pending remember is left for its real result.
        ClientState.reset();
        pending(true, "play.example.com", "Steve", "NewPass_123!", rid + 2);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginOk(rid + 999));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"));
        assertNotNull(ClientState.pendingRememberServer, "stale result must not consume pending remember");
    }

    @Test
    void proactiveChatOkDoesNotConsumePendingGuiLogin() {
        long rid = 0x4000L;
        ClientConfig.rememberLogin("play.example.com", "Steve", "SavedPass_1!");
        pending(true, "play.example.com", "Steve", "NewPass_123!", rid);
        ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT,
                ProtocolCodec.authResult(0, 0L, ResultCode.OK, 0xFF, 0L, 0L, 1));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "a requestId==0 proactive OK must never save/clear the pending GUI login record");
        assertNotNull(ClientState.pendingRememberServer,
                "a requestId==0 proactive OK must not consume pending remember state");
    }

    @Test
    void loginLayoutConstantsInvariantsAndCheckboxGeometry() {
        assertEquals(124, VanillaUiLayout.LOGIN_REMEMBER_Y);
        assertEquals(138, VanillaUiLayout.LOGIN_INFO_Y);
        assertEquals(150, VanillaUiLayout.LOGIN_PRIMARY_Y);
        assertEquals(178, VanillaUiLayout.LOGIN_SECONDARY_Y);
        assertEquals(207, VanillaUiLayout.STATUS_Y);
        assertEquals(62, VanillaUiLayout.REG_LABEL1_Y);
        assertEquals(72, VanillaUiLayout.REG_INPUT1_Y);
        assertEquals(97, VanillaUiLayout.REG_LABEL2_Y);
        assertEquals(107, VanillaUiLayout.REG_INPUT2_Y);
        assertEquals(131, VanillaUiLayout.REG_RULES_Y);
        assertEquals(154, VanillaUiLayout.REG_PRIMARY_Y);
        assertEquals(182, VanillaUiLayout.REG_SECONDARY_Y);
        assertTrue(VanillaUiLayout.referenceRowsFit(), "all reference rows fit 240 logical px");
        int boxX = 100;
        int rememberY = 124;
        int textW = 60;
        assertEquals(178, VanillaUiLayout.rememberHitRight(boxX, textW));
        assertTrue(VanillaUiLayout.rememberHit(100, 123, boxX, rememberY, textW));
        assertTrue(VanillaUiLayout.rememberHit(178, 136, boxX, rememberY, textW));
        assertFalse(VanillaUiLayout.rememberHit(99, 124, boxX, rememberY, textW));
        assertFalse(VanillaUiLayout.rememberHit(179, 124, boxX, rememberY, textW));
        assertFalse(VanillaUiLayout.rememberHit(100, 122, boxX, rememberY, textW));
        assertFalse(VanillaUiLayout.rememberHit(100, 137, boxX, rememberY, textW));
        assertEquals("[102, 129, 104, 131, 103, 130, 105, 132, 105, 128, 107, 130, 106, 127, 108, 129, 107, 126, 109, 128]",
                java.util.Arrays.toString(VanillaUiLayout.rememberCheckRects(boxX, rememberY)));
    }

    @Test
    void screenAndStateSourcePinsCoverRememberFlow() throws Exception {
        String screen = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
        assertTrue(screen.contains("ClientConfig.rememberedPasswordFor("));
        assertTrue(screen.contains("ClientConfig.currentServerKey()") && screen.contains("ClientConfig.currentUsername()"));
        assertTrue(screen.contains("this.passwordBox.setValue(remembered)") && screen.contains("this.rememberChecked = true"));
        assertTrue(screen.contains("rememberAutofillDone"), "autofill must be one-shot per screen instance");
        assertTrue(screen.contains("firstInit && !this.registerForm"), "resize/rebuild must not re-fill or overwrite input");
        assertTrue(screen.contains("ClientState.submit(this.registerForm, pw, confirm,"));
        assertTrue(screen.contains("!this.registerForm && this.rememberChecked"));
        assertTrue(screen.contains("drawRememberCheckbox(") && screen.contains("unilogin.gui.checkbox.rememberPassword"));
        assertTrue(screen.contains("public boolean mouseClicked(double mouseX, double mouseY, int button)"));
        assertTrue(screen.contains("super.mouseClicked(mouseX, mouseY, button)"));
        assertTrue(screen.contains("VanillaUiLayout.rememberHit("));
        assertTrue(screen.contains("VanillaUiLayout.rememberCheckRects("));
        String state = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/ClientState.java")), StandardCharsets.UTF_8);
        assertTrue(state.contains("public static String submit(boolean register, String password, String confirm, boolean remember)"));
        assertTrue(state.contains("ClientConfig.rememberLogin(rememberServer, rememberUsername, rememberPassword)"));
        assertTrue(state.contains("ClientConfig.forgetRememberedIfMatches(rememberServer, rememberUsername)"));
        assertTrue(state.contains("ar.code == ResultCode.ERR_INVALID_PASSWORD && pendingLogin"));
        assertTrue(state.contains("clearPendingRemember()"));
    }
}
