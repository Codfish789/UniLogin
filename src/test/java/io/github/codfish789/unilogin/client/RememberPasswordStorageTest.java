package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.Frames;
import io.github.codfish789.unilogin.protocol.ResultCode;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Legacy Forge client.json remember-password storage and AuthResult save/clear semantics. */
public class RememberPasswordStorageTest {

    private File dir;
    private File cfg;

    @Before
    public void setUp() throws Exception {
        dir = new File("build/test-db/remember-" + System.nanoTime());
        dir.mkdirs();
        cfg = new File(dir, "client.json");
        resetRuntimeState();
        ClientRuntime.configFileOverride = cfg;
        ClientRuntime.loadConfig();
    }

    @After
    public void tearDown() {
        resetRuntimeState();
        ClientRuntime.configFileOverride = null;
    }

    private static void resetRuntimeState() {
        ClientRuntime.lastUiMode = null;
        ClientRuntime.keybind = "NONE";
        ClientRuntime.rememberedServer = null;
        ClientRuntime.rememberedUsername = null;
        ClientRuntime.rememberedPassword = null;
        ClientRuntime.pendingRequestId = 0;
        ClientRuntime.pendingAction = 0;
        ClientRuntime.authenticated = false;
        ClientRuntime.incompatible = false;
        ClientRuntime.kickPending = false;
        ClientRuntime.clearPendingRemember();
    }

    private void reloadFromDisk() {
        ClientRuntime.rememberedServer = null;
        ClientRuntime.rememberedUsername = null;
        ClientRuntime.rememberedPassword = null;
        ClientRuntime.loadConfig();
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private void setPendingLogin(long requestId, boolean remember, String password, String server, String username) {
        ClientRuntime.pendingRequestId = requestId;
        ClientRuntime.pendingAction = Frames.ACTION_LOGIN;
        ClientRuntime.pendingRemember = remember;
        ClientRuntime.pendingPassword = password;
        ClientRuntime.pendingServer = server;
        ClientRuntime.pendingUsername = username;
    }

    private void authOkLogin(long requestId) {
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, requestId,
                ResultCode.OK, 0, 0, 0, 1));
    }

    @Test
    public void rememberLoginWritesObfuscatedRecordAndPreservesExistingFields() throws Exception {
        ClientRuntime.lastUiMode = "GUI";
        ClientRuntime.keybind = "K";
        ClientRuntime.saveConfig();
        ClientRuntime.rememberLogin("PLAY.Example.COM", "Steve", "P@ssw0rd!");
        String json = read(cfg);
        assertTrue("canonical server key lowercased: " + json, json.contains("\"rememberedServer\": \"play.example.com\""));
        assertTrue(json.contains("\"rememberedUsername\": \"Steve\""));
        assertTrue(json.contains("\"rememberedPassword\": \"v1:uUakU45SmSCkgF+1+A==\""));
        assertFalse("file must not contain the plaintext password", json.contains("P@ssw0rd!"));
        assertTrue("lastUiMode preserved", json.contains("\"lastUiMode\": \"GUI\""));
        assertTrue("keybind preserved", json.contains("\"keybind\": \"K\""));
        int kb = json.indexOf("\"keybind\"");
        int rs = json.indexOf("\"rememberedServer\"");
        int ru = json.indexOf("\"rememberedUsername\"");
        int rp = json.indexOf("\"rememberedPassword\"");
        assertTrue("remembered fields appended after keybind in order", kb > 0 && kb < rs && rs < ru && ru < rp);

        reloadFromDisk();
        assertEquals("P@ssw0rd!", ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("P@ssw0rd!", ClientRuntime.rememberedPasswordFor("PLAY.EXAMPLE.COM", "steve"));
        assertNull(ClientRuntime.rememberedPasswordFor("other.example.com", "Steve"));
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Alex"));
        assertEquals("GUI", ClientRuntime.lastUiMode);
        assertEquals("K", ClientRuntime.keybind);
    }

    @Test
    public void oldThreeKeyFileLoadsWithNoRecordAndSaveKeepsFields() throws Exception {
        write(cfg, "{\"configVersion\":1,\"lastUiMode\":\"CHAT\",\"keybind\":\"N\"}");
        ClientRuntime.loadConfig();
        assertEquals("CHAT", ClientRuntime.lastUiMode);
        assertEquals("N", ClientRuntime.keybind);
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));

        ClientRuntime.rememberLogin("play.example.com", "Steve", "hunter2");
        String json = read(cfg);
        assertTrue(json.contains("\"configVersion\": 1"));
        assertTrue(json.contains("\"lastUiMode\": \"CHAT\""));
        assertTrue(json.contains("\"keybind\": \"N\""));
        assertTrue(json.contains("\"rememberedPassword\": \"v1:"));
    }

    @Test
    public void forgetAndMismatchSemantics() throws Exception {
        ClientRuntime.lastUiMode = "CHAT";
        ClientRuntime.keybind = "B";
        ClientRuntime.rememberLogin("a.example.com", "Steve", "secret");
        ClientRuntime.forgetRememberedIfMatches("b.example.com", "Steve");
        assertEquals("secret", ClientRuntime.rememberedPasswordFor("a.example.com", "Steve"));
        ClientRuntime.forgetRememberedIfMatches("a.example.com", "Alex");
        assertEquals("secret", ClientRuntime.rememberedPasswordFor("a.example.com", "Steve"));
        ClientRuntime.forgetRememberedIfMatches("A.EXAMPLE.COM", "steve");
        assertNull(ClientRuntime.rememberedPasswordFor("a.example.com", "Steve"));
        String json = read(cfg);
        assertFalse(json.contains("rememberedServer"));
        assertFalse(json.contains("rememberedUsername"));
        assertFalse(json.contains("rememberedPassword"));
        assertTrue("existing fields stay", json.contains("\"lastUiMode\": \"CHAT\"") && json.contains("\"keybind\": \"B\""));

        ClientRuntime.rememberLogin("a", "u", "pw");
        assertTrue(read(cfg).contains("rememberedPassword"));
        ClientRuntime.forgetRemembered();
        assertNull(ClientRuntime.rememberedPasswordFor("a", "u"));
        assertFalse(read(cfg).contains("rememberedPassword"));
        // empty password is equivalent to forget
        ClientRuntime.rememberLogin("a", "u", "pw");
        ClientRuntime.rememberLogin("a", "u", "");
        assertNull(ClientRuntime.rememberedPasswordFor("a", "u"));
        assertFalse(read(cfg).contains("rememberedPassword"));
    }

    @Test
    public void corruptOrInvalidRecordReturnsNullWithoutThrowing() throws Exception {
        write(cfg, "{\"configVersion\":1,\"lastUiMode\":\"GUI\",\"keybind\":\"NONE\","
                + "\"rememberedServer\":\"s\",\"rememberedUsername\":\"u\",\"rememberedPassword\":\"v1:AAAA\"}");
        ClientRuntime.loadConfig();
        assertNull(ClientRuntime.rememberedPasswordFor("s", "u"));
        write(cfg, "{\"configVersion\":1,\"rememberedServer\":123,\"rememberedUsername\":\"u\","
                + "\"rememberedPassword\":\"v1:AAAA\"}");
        ClientRuntime.loadConfig();
        assertNull(ClientRuntime.rememberedPasswordFor("123", "u"));
        write(cfg, "{not json");
        ClientRuntime.loadConfig();
        assertNull(ClientRuntime.rememberedPasswordFor("s", "u"));
    }

    @Test
    public void checkedLoginSuccessSavesNewRecordAndClearsPending() {
        ClientRuntime.rememberLogin("old.example.com", "Old", "oldpass");
        setPendingLogin(77L, true, "NewPass!", "new.example.com", "Steve");
        authOkLogin(77L);
        assertEquals("NewPass!", ClientRuntime.rememberedPasswordFor("new.example.com", "Steve"));
        assertNull(ClientRuntime.rememberedPasswordFor("old.example.com", "Old"));
        assertFalse(ClientRuntime.pendingRemember);
        assertNull(ClientRuntime.pendingPassword);
        assertNull(ClientRuntime.pendingServer);
        assertNull(ClientRuntime.pendingUsername);
    }

    @Test
    public void uncheckedLoginSuccessClearsOnlyMatchingRecord() {
        ClientRuntime.rememberLogin("play.example.com", "Steve", "oldpass");
        setPendingLogin(78L, false, "typed", "play.example.com", "Steve");
        authOkLogin(78L);
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));

        ClientRuntime.rememberLogin("other.example.com", "Alex", "keep");
        setPendingLogin(79L, false, "typed", "play.example.com", "Steve");
        authOkLogin(79L);
        assertEquals("keep", ClientRuntime.rememberedPasswordFor("other.example.com", "Alex"));
    }

    @Test
    public void invalidPasswordClearsMatchingRecordRegardlessOfCheckbox() {
        ClientRuntime.rememberLogin("play.example.com", "Steve", "oldpass");
        setPendingLogin(80L, true, "wrong", "play.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 80L,
                ResultCode.ERR_INVALID_PASSWORD, 2, 0, 0, 0));
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));

        ClientRuntime.rememberLogin("other.example.com", "Alex", "keep");
        setPendingLogin(81L, true, "wrong", "play.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 81L,
                ResultCode.ERR_INVALID_PASSWORD, 2, 0, 0, 0));
        assertEquals("only matching record may be cleared", "keep", ClientRuntime.rememberedPasswordFor("other.example.com", "Alex"));
    }

    @Test
    public void otherErrorsRegisterChatAndStaleResultsLeaveRecordUntouched() {
        ClientRuntime.rememberLogin("play.example.com", "Steve", "saved");
        setPendingLogin(82L, true, "typed", "play.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 82L,
                ResultCode.ERR_SERVER_BUSY, 3, 1000, 0, 0));
        assertEquals("other errors keep record", "saved", ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));

        // Register OK (auto-login) with a register pending action must not save or clear.
        ClientRuntime.pendingRequestId = 83L;
        ClientRuntime.pendingAction = Frames.ACTION_REGISTER;
        ClientRuntime.pendingRemember = true;
        ClientRuntime.pendingPassword = "registerpw";
        ClientRuntime.pendingServer = "play.example.com";
        ClientRuntime.pendingUsername = "NewPlayer";
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_REGISTER, 83L,
                ResultCode.OK, 0, 0, 0, 1));
        assertEquals("register leaves record untouched", "saved", ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));

        // Chat / passive success (no pending request id, activeOk shortcut) must not clear/save.
        resetRuntimeState();
        ClientRuntime.loadConfig();
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 0L,
                ResultCode.OK, 0, 0, 0, 1));
        assertEquals("activeOk/chat success leaves record untouched", "saved",
                ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));

        // Stale requestId result must not be applied to a newer pending request.
        setPendingLogin(84L, true, "newpw", "new.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 999L,
                ResultCode.OK, 0, 0, 0, 1));
        assertEquals("stale result does not overwrite old record", "saved",
                ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        assertEquals("stale result does not clear pending", Boolean.TRUE, Boolean.valueOf(ClientRuntime.pendingRemember));
    }
}
