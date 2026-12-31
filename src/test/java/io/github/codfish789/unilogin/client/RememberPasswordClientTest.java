package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;

import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.client.VanillaUiLayout;
import io.github.codfish789.unilogin.core.protocol.Messages;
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
    void unknownServerCannotSaveOrReturnCredentials() {
        ClientConfig.rememberLogin("unknown", "SessionUser", "ignored");
        assertNull(ClientConfig.rememberedPasswordFor("unknown", "SessionUser"));
        assertNull(ClientConfig.rememberedPasswordFor(" UNKNOWN ", "SessionUser"));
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
        assertNull(ClientState.pendingRememberPassword,
                "accepted proactive OK clears the plaintext password from the now-stale pending login");
    }

    private static Object allocateInstance(Class<?> type) throws Exception {
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
        return unsafe.allocateInstance(type);
    }

    /** Reflection-only fake Minecraft/player so the real ClientState.submit path can run in a unit test. */
    private static final class FakeClient implements AutoCloseable {
        private final Class<?> mcClass;
        private final Object mc;
        private final Object previousInstance;
        private final Object previousUser;
        private final Object previousPlayer;

        FakeClient(String sessionUsername, String profileUsername, List<byte[]> sent) throws Exception {
            mcClass = Class.forName("net.minecraft.client.Minecraft");
            mc = allocateInstance(mcClass);
            Field instanceField = mcClass.getDeclaredField("instance");
            instanceField.setAccessible(true);
            previousInstance = instanceField.get(null);
            instanceField.set(null, mc);

            Object user = allocateInstance(Class.forName("net.minecraft.client.User"));
            Field nameField = user.getClass().getDeclaredField("name");
            nameField.setAccessible(true);
            nameField.set(user, sessionUsername);
            Field userField = mcClass.getDeclaredField("user");
            userField.setAccessible(true);
            previousUser = userField.get(mc);
            userField.set(mc, user);

            // Registries are needed only so the fake LocalPlayer can initialize in this headless test.
            try {
                Class.forName("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
            } catch (Throwable ignored) {
                // already detected
            }
            try {
                Class.forName("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
            } catch (Throwable ignored) {
                // Forge 47's NetworkHooks.init hook can fail after the registries were bootstrapped;
                // LocalPlayer initialization only needs the bootstrapped registries.
            }
            Object player = allocateInstance(Class.forName("net.minecraft.client.player.LocalPlayer"));
            Field profileField = Class.forName("net.minecraft.world.entity.player.Player")
                    .getDeclaredField("gameProfile");
            profileField.setAccessible(true);
            profileField.set(player, new GameProfile(UUID.randomUUID(), profileUsername));
            Field playerField = mcClass.getField("player");
            previousPlayer = playerField.get(mc);
            playerField.set(mc, player);

            // An unresolved address must never be a credential key. Give this simulated
            // connection a real server entry so a successful submission can be remembered.
            Object server = allocateInstance(Class.forName("net.minecraft.client.multiplayer.ServerData"));
            server.getClass().getField("ip").set(server, "play.example.test:25565");
            Object listener = allocateInstance(Class.forName("net.minecraft.client.multiplayer.ClientPacketListener"));
            Field serverData = listener.getClass().getSuperclass().getDeclaredField("serverData");
            serverData.setAccessible(true);
            serverData.set(listener, server);
            Field connection = player.getClass().getField("connection");
            connection.setAccessible(true);
            connection.set(player, listener);

            ClientState.sendForTesting = (type, frame) -> sent.add(frame);
        }

        @Override
        public void close() throws Exception {
            ClientState.sendForTesting = null;
            Field userField = mcClass.getDeclaredField("user");
            userField.setAccessible(true);
            userField.set(mc, previousUser);
            mcClass.getField("player").set(mc, previousPlayer);
            Field instanceField = mcClass.getDeclaredField("instance");
            instanceField.setAccessible(true);
            instanceField.set(null, previousInstance);
        }
    }

    private static final class ChallengeFixture {
        final Messages.Challenge challenge;
        final PrivateKey privateKey;

        ChallengeFixture() throws Exception {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048);
            KeyPair pair = kpg.generateKeyPair();
            privateKey = pair.getPrivate();
            challenge = new Messages.Challenge(new byte[16], pair.getPublic().getEncoded(),
                    Protocol.UI_MODE_GUI, 120, 180, 3, 1, 128, ".*", "Test Server", "Welcome");
        }
    }

    private static AuthSubmitCrypto.Opened openSubmit(byte[] appFrame, PrivateKey privateKey) throws Exception {
        Messages.AuthSubmit frame = ProtocolCodec.parseAuthSubmit(appFrame);
        return AuthSubmitCrypto.open(privateKey, frame.requestId, frame.rsaCiphertext, frame.iv, frame.ciphertext);
    }

    private static void readyGuiLogin(Messages.Challenge challenge) {
        ClientState.reset();
        ClientState.phase = ClientState.Phase.GUI_OPEN;
        ClientState.challenge = challenge;
        ClientState.deadline = System.currentTimeMillis() + 60000L;
        ClientState.helloSent = true;
    }

    @Test
    void inFlightResubmitKeepsPendingRememberAndFirstResultSavesFirstPassword() throws Exception {
        ChallengeFixture fixture = new ChallengeFixture();
        List<byte[]> sent = new ArrayList<>();
        try (FakeClient ignored = new FakeClient("SessionUser", "ProfileUser", sent)) {
            String server = ClientConfig.currentServerKey();
            assertEquals("play.example.test:25565", server);
            readyGuiLogin(fixture.challenge);
            assertNull(ClientState.submit(false, "FirstPass_1!", "", true), "first submit accepted");
            long rid = ClientState.pendingId;
            assertTrue(rid != 0 && ClientState.isPending(), "first submit creates an in-flight request");
            assertEquals(1, sent.size(), "first submit sends exactly one frame");
            AuthSubmitCrypto.Opened opened = openSubmit(sent.get(0), fixture.privateKey);
            try {
                assertEquals("ProfileUser", opened.username,
                        "AuthSubmit protocol username must come from the player's game profile");
                assertEquals("FirstPass_1!", new String(opened.password, StandardCharsets.UTF_8));
            } finally {
                opened.wipe();
            }
            assertTrue(ClientState.pendingRemember, "checked login snapshots remember=true");
            assertEquals("FirstPass_1!", ClientState.pendingRememberPassword);
            assertEquals("SessionUser", ClientState.pendingRememberUsername,
                    "remember-password key must come from the session user, not the profile name");

            assertEquals("unilogin.gui.error.submitting",
                    ClientState.submit(false, "SecondPass_2!", "", false),
                    "in-flight resubmit is rejected as submitting");
            assertEquals(rid, ClientState.pendingId, "in-flight resubmit keeps the first requestId");
            assertTrue(ClientState.pendingRemember, "in-flight resubmit must not clear pending remember");
            assertEquals("FirstPass_1!", ClientState.pendingRememberPassword,
                    "in-flight resubmit must not overwrite the first password snapshot");
            assertEquals("SessionUser", ClientState.pendingRememberUsername);
            assertEquals(server, ClientState.pendingRememberServer);
            assertEquals(1, sent.size(), "in-flight resubmit must not send a second frame");

            ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginOk(rid));
            assertEquals("FirstPass_1!", ClientConfig.rememberedPasswordFor(server, "SessionUser"),
                    "the first matching OK saves the first submitted password under the session user");
            assertNull(ClientConfig.rememberedPasswordFor(server, "ProfileUser"),
                    "the player profile name is not the remember-password key");
            assertNull(ClientState.pendingRememberServer, "matching OK consumes pending remember");
        }
    }

    @Test
    void inFlightResubmitThenInvalidPasswordStillClearsMatchingRecord() throws Exception {
        ChallengeFixture fixture = new ChallengeFixture();
        List<byte[]> sent = new ArrayList<>();
        try (FakeClient ignored = new FakeClient("SessionUser", "ProfileUser", sent)) {
            String server = ClientConfig.currentServerKey();
            assertEquals("play.example.test:25565", server);
            ClientConfig.rememberLogin(server, "SessionUser", "OldPass_123!");
            readyGuiLogin(fixture.challenge);
            assertNull(ClientState.submit(false, "WrongPass_1!", "", true), "first submit accepted");
            long rid = ClientState.pendingId;
            assertTrue(rid != 0 && ClientState.isPending());
            assertEquals(1, sent.size());
            AuthSubmitCrypto.Opened opened = openSubmit(sent.get(0), fixture.privateKey);
            try {
                assertEquals("ProfileUser", opened.username,
                        "AuthSubmit protocol username still comes from the player's game profile");
            } finally {
                opened.wipe();
            }
            assertEquals("SessionUser", ClientState.pendingRememberUsername);

            assertEquals("unilogin.gui.error.submitting",
                    ClientState.submit(false, "DifferentPass_2!", "", false),
                    "in-flight resubmit is rejected as submitting");
            assertEquals(rid, ClientState.pendingId);
            assertTrue(ClientState.pendingRemember);
            assertEquals("WrongPass_1!", ClientState.pendingRememberPassword);
            assertEquals(1, sent.size(), "in-flight resubmit must not send a second frame");

            ClientState.onServerFrame(Protocol.S2C_AUTH_RESULT, loginError(rid, ResultCode.ERR_INVALID_PASSWORD));
            assertNull(ClientConfig.rememberedPasswordFor(server, "SessionUser"),
                    "matching ERR_INVALID_PASSWORD still clears the record after an in-flight resubmit");
            assertNull(ClientState.pendingRememberServer, "matching error consumes pending remember");
        }
    }

    @Test
    void idnHomographServerAndUsernameKeysNeverCrossMatch() throws Exception {
        // Record for ASCII i.example.com:25565 (canonical lower-case host:port).
        ClientConfig.rememberLogin("I.Example.COM:25565", "Ivan", "IdnPass_1!");
        assertEquals("i.example.com:25565", json().get("rememberedServer").getAsString(),
                "rememberedServer stores the canonical host:port key");
        assertEquals("IdnPass_1!", ClientConfig.rememberedPasswordFor("i.example.com:25565", "ivan"),
                "case-insensitive ASCII host and username match");
        assertEquals("IdnPass_1!", ClientConfig.rememberedPasswordFor("I.EXAMPLE.COM:25565", "IVAN"));
        assertNull(ClientConfig.rememberedPasswordFor("\u0131.example.com:25565", "Ivan"),
                "dotless-i host is a different DNS name and must never receive the i.example.com password");
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com", "Ivan"),
                "a different port is a different server key");
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com:25565", "\u0131van"),
                "a dotless-i username must not match Ivan");
        ClientConfig.forgetRememberedIfMatches("\u0131.example.com:25565", "Ivan");
        assertEquals("IdnPass_1!", ClientConfig.rememberedPasswordFor("i.example.com:25565", "Ivan"),
                "forgetting a homograph host must not clear the real record");

        // Reverse direction: save for the dotless-i host, canonicalised to punycode.
        ClientConfig.rememberLogin("\u0131.example.com:25565", "Ivan", "DotlessPass_2!");
        assertEquals("xn--cfa.example.com:25565", json().get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("i.example.com:25565", "Ivan"),
                "the ASCII-i host must not read the dotless-i record");
        assertEquals("DotlessPass_2!", ClientConfig.rememberedPasswordFor("XN--CFA.example.com:25565", "ivan"));
        ClientConfig.forgetRememberedIfMatches("i.example.com:25565", "Ivan");
        assertEquals("DotlessPass_2!", ClientConfig.rememberedPasswordFor("\u0131.example.com:25565", "Ivan"));
        ClientConfig.forgetRememberedIfMatches("xn--cfa.example.com:25565", "IVAN");
        assertNull(ClientConfig.rememberedPasswordFor("\u0131.example.com:25565", "Ivan"));

        // IDN host saves/autofills under its canonical punycode key; a lookalike ASCII spelling differs.
        ClientConfig.rememberLogin("B\u00dcCHER.example", "Ivan", "IdnPass_3!");
        assertEquals("xn--bcher-kva.example", json().get("rememberedServer").getAsString());
        assertEquals("IdnPass_3!", ClientConfig.rememberedPasswordFor("b\u00fccher.example", "Ivan"));
        assertEquals("IdnPass_3!", ClientConfig.rememberedPasswordFor("xn--bcher-kva.example", "IVAN"));
        assertNull(ClientConfig.rememberedPasswordFor("bucher.example", "Ivan"));

        // IDNA2003 folds sharp-s to "ss". faß.de and fass.de are distinct registrable names and
        // must neither read nor clear each other's record (key uses the opaque "u:" form).
        ClientConfig.rememberLogin("fa\u00df.de", "Ivan", "SharpPass_4!");
        assertEquals("u:fa\u00df.de", json().get("rememberedServer").getAsString());
        assertEquals("SharpPass_4!", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Ivan"));
        assertEquals("SharpPass_4!", ClientConfig.rememberedPasswordFor("FA\u00df.DE", "ivan"));
        assertNull(ClientConfig.rememberedPasswordFor("fass.de", "Ivan"),
                "fass.de must not receive the fa\u00df.de password");
        ClientConfig.forgetRememberedIfMatches("fass.de", "Ivan");
        assertEquals("SharpPass_4!", ClientConfig.rememberedPasswordFor("fa\u00df.de", "Ivan"),
                "forgetting fass.de must not clear the fa\u00df.de record");
        ClientConfig.forgetRememberedIfMatches("FA\u00df.DE", "IVAN");
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Ivan"));

        ClientConfig.rememberLogin("fass.de", "Ivan", "AsciiPass_5!");
        assertEquals("fass.de", json().get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Ivan"),
                "fa\u00df.de must not receive the fass.de password");
        assertEquals("AsciiPass_5!", ClientConfig.rememberedPasswordFor("FASS.DE", "ivan"));

        ClientConfig.rememberLogin("stra\u00dfe.de", "Ivan", "StrassePass_6!");
        assertEquals("u:stra\u00dfe.de", json().get("rememberedServer").getAsString());
        assertNull(ClientConfig.rememberedPasswordFor("strasse.de", "Ivan"));
        assertEquals("StrassePass_6!", ClientConfig.rememberedPasswordFor("STRA\u00dfE.DE", "ivan"));
        ClientConfig.rememberLogin("strasse.de", "Ivan", "AsciiStrassePass_7!");
        assertNull(ClientConfig.rememberedPasswordFor("stra\u00dfe.de", "Ivan"));

        // Port and case normalization also apply to the opaque raw-key form.
        ClientConfig.rememberLogin("FA\u00df.DE:25565", "Ivan", "SharpPortPass_8!");
        assertEquals("u:fa\u00df.de:25565", json().get("rememberedServer").getAsString());
        assertEquals("SharpPortPass_8!", ClientConfig.rememberedPasswordFor("fa\u00df.de:25565", "ivan"));
        assertNull(ClientConfig.rememberedPasswordFor("fass.de:25565", "Ivan"));
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de", "Ivan"));
        ClientConfig.forgetRememberedIfMatches("FA\u00df.DE:25565", "IVAN");
        assertNull(ClientConfig.rememberedPasswordFor("fa\u00df.de:25565", "Ivan"));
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
        String screenSquashed = screen.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ")
                .replaceAll("\\s+", " ");
        assertTrue(screenSquashed.contains(
                        "if (this.registerForm) { this.rememberChecked = false; } else if (firstInit) { this.rememberChecked = false; }"),
                "Register init always clears the checkbox; non-first Login init preserves the user's choice");
        assertTrue(screenSquashed.contains(
                        "if (firstInit && !this.registerForm) { String remembered = ClientConfig.rememberedPasswordFor("),
                "only the first Login init autofills; Login -> Register -> Login stays unchecked and is not re-filled");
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
        assertTrue(state.contains("username = Minecraft.getInstance().player == null ? \"\" : Minecraft.getInstance().player.getGameProfile().getName();"),
                "AuthSubmit protocol username must stay sourced from the player's game profile");
        assertTrue(state.contains("String rememberUsername = ClientConfig.currentUsername();"),
                "remember-password key uses the session user helper");
        assertTrue(state.contains("? username : rememberUsername;"),
                "remember-password key falls back to the profile username only when the session user is empty");
        assertTrue(state.contains("clearPendingRemember()"));
        String stateSquashed = state.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ")
                .replaceAll("\\s+", " ");
        int pendingGuard = stateSquashed.indexOf("if (pendingId != 0) { return \"unilogin.gui.error.submitting\"; }");
        int clearAfterGuard = stateSquashed.indexOf("clearPendingRemember(); long now = System.currentTimeMillis();");
        assertTrue(pendingGuard >= 0 && clearAfterGuard > pendingGuard,
                "in-flight guard must precede clearing pending remember so repeated Enter keeps the snapshot");
    }

    @Test
    void renderBackgroundOverridePreventsDoubleDarkening() throws Exception {
        String screen = new String(Files.readAllBytes(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/UniLoginScreen.java")), StandardCharsets.UTF_8);
        String squashed = screen.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ")
                .replaceAll("\\s+", " ");
        assertTrue(squashed.contains(
                        "public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) { }"),
                "1.20.4 screen must override renderBackground as an empty no-op to avoid double darkening");
        int dirt = squashed.indexOf("this.renderDirtBackground(g);");
        int superRender = squashed.indexOf("super.render(g, mouseX, mouseY, partialTick);");
        assertTrue(dirt >= 0 && superRender > dirt,
                "explicit renderDirtBackground(g) must remain before super.render(...)");
    }

@Test
    void successWithInvalidAuthMethodNeverTouchesSavedRecord() throws Exception {
        long rid = 0x4100L;
        java.lang.reflect.Method m = ClientState.class.getDeclaredMethod("onAuthResult",
                io.github.codfish789.unilogin.core.protocol.Messages.AuthResult.class);
        m.setAccessible(true);
        ClientConfig.rememberLogin("play.example.com", "Steve", "SavedPass_1!");
        pending(true, "play.example.com", "Steve", "NewPass_123!", rid);
        m.invoke(null, new io.github.codfish789.unilogin.core.protocol.Messages.AuthResult(
                Protocol.ACTION_LOGIN, rid, ResultCode.OK, 0xFF, 0L, 0L, 99));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "invalid authMethod must not overwrite the saved record");
        assertNull(ClientState.pendingRememberServer);
        ClientState.reset();
        pending(false, "play.example.com", "Steve", "NewPass_123!", rid + 1);
        m.invoke(null, new io.github.codfish789.unilogin.core.protocol.Messages.AuthResult(
                Protocol.ACTION_LOGIN, rid + 1, ResultCode.OK, 0xFF, 0L, 0L, 0));
        assertEquals("SavedPass_1!", ClientConfig.rememberedPasswordFor("play.example.com", "Steve"),
                "invalid authMethod must not clear the saved record");
        assertNull(ClientState.pendingRememberServer);
        ClientState.reset();
        ClientConfig.rememberLogin("other.example.com", "Alex", "ControlPass_1!");
        pending(true, "other.example.com", "Alex", "ControlNew_1!", rid + 2);
        m.invoke(null, new io.github.codfish789.unilogin.core.protocol.Messages.AuthResult(
                Protocol.ACTION_LOGIN, rid + 2, ResultCode.OK, 0xFF, 0L, 0L, 1));
        assertEquals("ControlNew_1!", ClientConfig.rememberedPasswordFor("other.example.com", "Alex"),
                "real success still saves");
    }
}
