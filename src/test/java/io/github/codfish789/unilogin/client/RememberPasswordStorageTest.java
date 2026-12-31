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
        ClientRuntime.suppressAutofill = false;
        ClientRuntime.drainMainQueue();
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
    public void sensitiveCommandsSuppressImmediatelyAndForgetOnlyTheMatchingRecord() throws Exception {
        for (String command : new String[]{"/LOGOUT", "/unregister example", "/changepassword old new", "/cp old new"}) {
            ClientRuntime.suppressAutofill = false;
            ClientRuntime.rememberLogin("play.example.com", "Steve", "TestPass1");
            ClientRuntime.onSensitiveClientCommand(command, "PLAY.example.com", "steve");
            assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
            ClientRuntime.resetForNewSession();
            ClientRuntime.drainMainQueue();
            reloadFromDisk();
            assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
            assertFalse(read(cfg).contains("rememberedPassword"));
        }
        ClientRuntime.rememberLogin("play.example.com", "Steve", "TestPass2");
        ClientRuntime.onSensitiveClientCommand("/logout", "other.example.com", "Steve");
        ClientRuntime.drainMainQueue();
        ClientRuntime.resetForNewSession();
        ClientRuntime.onSensitiveClientCommand("/logoutLater", "play.example.com", "Steve");
        ClientRuntime.drainMainQueue();
        assertEquals("TestPass2", ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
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

    @Test
    public void serverKeyNormalizationBlocksIdnHomographAndCanonicalizesStoredRecord() throws Exception {
        // IDN homograph: ASCII i.example.com must not autofill for dotless-i host, and vice versa.
        ClientRuntime.rememberLogin("i.example.com", "Steve", "secret-ascii-i");
        assertEquals("secret-ascii-i", ClientRuntime.rememberedPasswordFor("I.EXAMPLE.COM", "steve"));
        assertNull("dotless-i host must not match ASCII i record",
                ClientRuntime.rememberedPasswordFor("\u0131.example.com", "Steve"));

        ClientRuntime.rememberLogin("\u0131.example.com", "Steve", "secret-dotless-i");
        assertTrue("dotless host must be stored as IDNA ASCII: " + read(cfg),
                read(cfg).contains("\"rememberedServer\": \"xn--cfa.example.com\""));
        assertNull("ASCII i host must not match dotless-i record",
                ClientRuntime.rememberedPasswordFor("i.example.com", "Steve"));
        assertEquals("secret-dotless-i", ClientRuntime.rememberedPasswordFor("XN--CFA.EXAMPLE.COM", "steve"));
        assertEquals("secret-dotless-i", ClientRuntime.rememberedPasswordFor("\u0131.example.com", "STEVE"));

        // Case and port are normalized; a different port remains a different server.
        ClientRuntime.rememberLogin("Play.Example.COM:25565", "Steve", "secret-play");
        assertTrue(read(cfg).contains("\"rememberedServer\": \"play.example.com:25565\""));
        assertEquals("secret-play", ClientRuntime.rememberedPasswordFor("PLAY.EXAMPLE.COM:25565", "STEVE"));
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com:25566", "Steve"));

        // Username dotless-i is distinct too (Java equalsIgnoreCase used to consider i == dotless i).
        ClientRuntime.rememberLogin("play.example.com", "iUser", "secret-user");
        assertEquals("secret-user", ClientRuntime.rememberedPasswordFor("play.example.com", "IUSER"));
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "\u0131User"));
        ClientRuntime.rememberLogin("play.example.com", "\u0131User", "secret-dotless-user");
        assertNull(ClientRuntime.rememberedPasswordFor("play.example.com", "iUser"));
        assertEquals("secret-dotless-user", ClientRuntime.rememberedPasswordFor("play.example.com", "\u0131USER"));

        // IDN host round-trips through canonical ASCII storage (Unicode and punycode both match).
        ClientRuntime.rememberLogin("B\u00fccher.example:25565", "Steve", "secret-idn");
        assertTrue(read(cfg).contains("\"rememberedServer\": \"xn--bcher-kva.example:25565\""));
        assertEquals("secret-idn", ClientRuntime.rememberedPasswordFor("xn--bcher-kva.example:25565", "Steve"));
        assertEquals("secret-idn", ClientRuntime.rememberedPasswordFor("b\u00fccher.example:25565", "STEVE"));

        // Forget is normalized too and must not clear a homograph record.
        ClientRuntime.rememberLogin("i.example.com", "Steve", "secret-i");
        ClientRuntime.forgetRememberedIfMatches("\u0131.example.com", "Steve");
        assertEquals("secret-i", ClientRuntime.rememberedPasswordFor("i.example.com", "Steve"));
        ClientRuntime.forgetRememberedIfMatches("I.EXAMPLE.COM", "steve");
        assertNull(ClientRuntime.rememberedPasswordFor("i.example.com", "Steve"));

        // Direct normalizer contract.
        assertEquals("i.example.com", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("I.Example.COM"));
        assertEquals("xn--cfa.example.com", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("\u0131.example.com"));
        assertEquals("play.example.com:25565", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("Play.Example.com:25565"));
        assertEquals("xn--bcher-kva.example:25565", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("B\u00fccher.example:25565"));
        assertEquals("[::1]:25565", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("[::1]:25565"));
        assertEquals("::1", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("::1"));
        assertEquals("", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize(null));
        assertEquals("", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("  "));
        assertEquals("local", io.github.codfish789.unilogin.core.client.ServerKeyNormalizer.normalize("LOCAL"));
    }

    @Test
    public void sharpSAndStrasseDomainsNeverCrossMatchAndRawKeyRoundTrips() throws Exception {
        // IDNA2003 folds sharp-s to "ss"; distinct registrable names must never share a key.
        ClientRuntime.rememberLogin("fa\u00df.de", "Steve", "secret-sharp-s");
        assertTrue("sharp-s host stored opaquely: " + read(cfg),
                read(cfg).contains("\"rememberedServer\": \"u:fa\u00df.de\""));
        assertEquals("secret-sharp-s", ClientRuntime.rememberedPasswordFor("fa\u00df.de", "Steve"));
        assertEquals("secret-sharp-s", ClientRuntime.rememberedPasswordFor("FA\u00df.DE", "STEVE"));
        assertNull("fa\u00df.de must not autofill for fass.de",
                ClientRuntime.rememberedPasswordFor("fass.de", "Steve"));

        ClientRuntime.rememberLogin("fass.de", "Steve", "secret-double-s");
        assertTrue(read(cfg).contains("\"rememberedServer\": \"fass.de\""));
        assertNull("fass.de must not autofill for fa\u00df.de",
                ClientRuntime.rememberedPasswordFor("fa\u00df.de", "Steve"));
        assertEquals("secret-double-s", ClientRuntime.rememberedPasswordFor("FASS.DE", "Steve"));

        ClientRuntime.rememberLogin("stra\u00dfe.de", "Steve", "secret-eszett");
        assertTrue(read(cfg).contains("\"rememberedServer\": \"u:stra\u00dfe.de\""));
        assertEquals("secret-eszett", ClientRuntime.rememberedPasswordFor("STRA\u00dfE.DE", "STEVE"));
        assertNull(ClientRuntime.rememberedPasswordFor("strasse.de", "Steve"));

        ClientRuntime.rememberLogin("stra\u00dfe.de:25565", "Steve", "secret-eszett-port");
        assertTrue(read(cfg).contains("\"rememberedServer\": \"u:stra\u00dfe.de:25565\""));
        assertEquals("secret-eszett-port", ClientRuntime.rememberedPasswordFor("stra\u00dfe.de:25565", "Steve"));
        assertNull(ClientRuntime.rememberedPasswordFor("strasse.de:25565", "Steve"));

        // The opaque raw-host key round-trips for the same host; forgetting it is normalized too.
        assertEquals("secret-eszett-port", ClientRuntime.rememberedPasswordFor("u:stra\u00dfe.de:25565", "Steve"));
        ClientRuntime.forgetRememberedIfMatches("strasse.de:25565", "Steve");
        assertEquals("secret-eszett-port", ClientRuntime.rememberedPasswordFor("stra\u00dfe.de:25565", "Steve"));
        ClientRuntime.forgetRememberedIfMatches("STRA\u00dfe.DE:25565", "STEVE");
        assertNull(ClientRuntime.rememberedPasswordFor("stra\u00dfe.de:25565", "Steve"));
    }
@Test
    public void successWithInvalidAuthMethodNeverTouchesSavedRecord() {
        ClientRuntime.rememberLogin("play.example.com", "Steve", "saved");
        setPendingLogin(90L, true, "newpw", "play.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 90L,
                ResultCode.OK, 0, 0, 0, 99));
        assertEquals("invalid authMethod must not overwrite the saved record", "saved",
                ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        assertFalse(ClientRuntime.pendingRemember);
        assertNull(ClientRuntime.pendingPassword);
        setPendingLogin(91L, false, "typed", "play.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 91L,
                ResultCode.OK, 0, 0, 0, 0));
        assertEquals("invalid authMethod must not clear the saved record", "saved",
                ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        setPendingLogin(92L, true, "newpw", "play.example.com", "Steve");
        ClientRuntime.handleAuthResult(new Frames.AuthResult(Frames.ACTION_LOGIN, 92L,
                ResultCode.OK, 0, 0, 0, 1));
        assertEquals("newpw", ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
    }

    @Test
    public void c06UnknownOrEmptyServerKeyNeverSavesOrAutofills() throws Exception {
        ClientRuntime.rememberLogin("unknown", "Steve", "Secret123!");
        assertNull(ClientRuntime.rememberedPasswordFor("unknown", "Steve"));
        ClientRuntime.rememberLogin(" <UNKNOWN> ", "Steve", "Secret123!");
        assertNull(ClientRuntime.rememberedPasswordFor("<unknown>", "Steve"));
        assertNull(ClientRuntime.rememberedServer);

        ClientRuntime.rememberLogin("", "Steve", "Secret123!");
        assertNull(ClientRuntime.rememberedPasswordFor("", "Steve"));

        // Even if a malicious/legacy client.json had rememberedServer="unknown", loadConfig rejects it.
        write(cfg, "{\"configVersion\":1,\"rememberedServer\":\"unknown\",\"rememberedUsername\":\"Steve\","
                + "\"rememberedPassword\":\"" + io.github.codfish789.unilogin.core.client.RememberedSecret.encode("unknown", "Steve", "Secret123!") + "\"}");
        ClientRuntime.loadConfig();
        assertNull("loaded unknown server key must be discarded", ClientRuntime.rememberedServer);
        assertNull("unknown server key must never autofill", ClientRuntime.rememberedPasswordFor("unknown", "Steve"));
    }

    @Test
    public void m04SensitiveCommandsSuppressAutofill() {
        ClientRuntime.rememberLogin("play.example.com", "Steve", "Secret123!");
        assertEquals("Secret123!", ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        ClientRuntime.onSensitiveClientCommand("/logout");
        assertTrue(ClientRuntime.suppressAutofill);
        assertNull("autofill must be suppressed after /logout",
                ClientRuntime.rememberedPasswordFor("play.example.com", "Steve"));
        ClientRuntime.resetForNewSession();
        assertFalse(ClientRuntime.suppressAutofill);
    }
}
