package io.github.codfish789.unilogin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.crypto.CryptoUtil;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.protocol.Wire;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Byte-exact contract vector tests: every protocol-vectors.json appFrame/wire must round-trip and
 * the AuthResult allowlist erratum must hold (25/26 are Kick-only).
 */
class ProtocolVectorTest {
    private static JsonObject root;
    private static Map<String, JsonObject> vectors;

    @BeforeAll
    static void load() throws Exception {
        String path = System.getProperty("unilogin.vectors");
        if (path == null) {
            path = "src/test/resources/protocol-vectors.json";
        }
        String text = Files.readString(Path.of(path), StandardCharsets.UTF_8);
        root = JsonParser.parseString(text).getAsJsonObject();
        vectors = new HashMap<>();
        for (JsonElement e : root.getAsJsonArray("vectors")) {
            JsonObject v = e.getAsJsonObject();
            vectors.put(v.get("name").getAsString(), v);
        }
        assertEquals(16, vectors.size(), "expected 16 vectors");
    }

    private static byte[] appFrame(String name) {
        return CryptoUtil.unhex(vectors.get(name).get("appFrameHex").getAsString());
    }

    private static byte[] wire(String name) {
        return CryptoUtil.unhex(vectors.get(name).get("wireHex").getAsString());
    }

    private static void assertLengths(String name, byte[] appFrame, byte[] wire) {
        JsonObject v = vectors.get(name);
        assertEquals(v.get("appFrameLen").getAsInt(), appFrame.length, name + " appFrameLen");
        assertEquals(v.get("wireLen").getAsInt(), wire.length, name + " wireLen");
        assertEquals(appFrame.length + 1, wire.length);
        assertEquals(v.get("appFrameLen").getAsInt() + 1, v.get("wireLen").getAsInt());
        assertEquals(appFrame[6] & 0xff, wire[0] & 0xff, name + " discriminator == messageType");
        assertArrayEquals(CryptoUtil.unhex(v.get("appFrameHex").getAsString()), appFrame);
        assertArrayEquals(CryptoUtil.unhex(v.get("wireHex").getAsString()), wire);
    }

    @Test
    void challengeVectorRoundTrips() throws Exception {
        JsonObject d = vectors.get("s2c_auth_challenge").getAsJsonObject("decoded");
        Messages.Challenge c = new Messages.Challenge();
        c.nonce = CryptoUtil.unhex(d.get("nonceHex").getAsString());
        c.rsaPublicKeyDer = CryptoUtil.unbase64(d.get("rsaPublicKeyDerBase64").getAsString());
        c.defaultUiMode = d.get("defaultUiMode").getAsInt();
        c.challengeTtlSeconds = d.get("challengeTtlSeconds").getAsInt();
        c.authTimeoutSeconds = d.get("authTimeoutSeconds").getAsInt();
        c.remainingAttempts = d.get("remainingAttempts").getAsInt();
        c.minPasswordLength = d.get("minPasswordLength").getAsInt();
        c.maxPasswordLength = d.get("maxPasswordLength").getAsInt();
        c.whitelistRegex = d.get("whitelistRegex").getAsString();
        c.title = d.get("title").getAsString();
        c.welcome = d.get("welcome").getAsString();
        byte[] built = c.encode();
        assertArrayEquals(appFrame("s2c_auth_challenge"), built);
        Messages.Challenge decoded = Messages.Challenge.decode(built);
        assertEquals(c.whitelistRegex, decoded.whitelistRegex);
        assertEquals(c.title, decoded.title);
        assertEquals(c.welcome, decoded.welcome);
        assertEquals(c.defaultUiMode, decoded.defaultUiMode);
        assertEquals(c.remainingAttempts, decoded.remainingAttempts);
        assertArrayEquals(c.nonce, decoded.nonce);
        assertArrayEquals(c.rsaPublicKeyDer, decoded.rsaPublicKeyDer);
    }

    @Test
    void modeStateVectorRoundTrips() throws Exception {
        JsonObject d = vectors.get("s2c_mode_state").getAsJsonObject("decoded");
        Messages.ModeState m = new Messages.ModeState();
        m.mode = d.get("mode").getAsInt();
        m.guiOpen = d.get("guiOpen").getAsInt();
        m.reason = d.get("reason").getAsInt();
        m.remainingAuthTimeoutSeconds = d.get("remainingAuthTimeoutSeconds").getAsInt();
        assertArrayEquals(appFrame("s2c_mode_state"), m.encode());
        Messages.ModeState dec = Messages.ModeState.decode(appFrame("s2c_mode_state"));
        assertEquals(m.mode, dec.mode);
        assertEquals(m.guiOpen, dec.guiOpen);
        assertEquals(m.reason, dec.reason);
        assertEquals(m.remainingAuthTimeoutSeconds, dec.remainingAuthTimeoutSeconds);
    }

    @Test
    void openGuiVectorRoundTrips() throws Exception {
        JsonObject d = vectors.get("s2c_open_gui").getAsJsonObject("decoded");
        Messages.OpenGui g = new Messages.OpenGui();
        g.form = d.get("form").getAsInt();
        g.remainingAuthTimeoutSeconds = d.get("remainingAuthTimeoutSeconds").getAsInt();
        g.reason = d.get("reason").getAsInt();
        assertArrayEquals(appFrame("s2c_open_gui"), g.encode());
        Messages.OpenGui dec = Messages.OpenGui.decode(appFrame("s2c_open_gui"));
        assertEquals(g.form, dec.form);
        assertEquals(g.reason, dec.reason);
        assertEquals(g.remainingAuthTimeoutSeconds, dec.remainingAuthTimeoutSeconds);
    }

    @Test
    void authResultVectorsRoundTrip() throws Exception {
        String[] names = {"s2c_auth_result_ok", "s2c_auth_result_invalid_password", "s2c_auth_result_rate_limited",
                "s2c_auth_result_account_banned", "s2c_auth_result_register_ok_login_required"};
        for (String name : names) {
            JsonObject d = vectors.get(name).getAsJsonObject("decoded");
            Messages.AuthResult r = new Messages.AuthResult();
            r.action = d.get("action").getAsInt();
            r.requestId = Long.parseUnsignedLong(d.get("requestIdHex").getAsString(), 16);
            r.code = d.get("code").getAsInt();
            r.remainingAttempts = d.get("remainingAttempts").getAsInt();
            r.retryAfterMs = d.get("retryAfterMs").getAsLong();
            r.banRemainingMs = d.get("banRemainingMs").getAsLong();
            r.authMethod = d.get("authMethod").getAsInt();
            assertArrayEquals(appFrame(name), r.encode(), name);
            Messages.AuthResult dec = Messages.AuthResult.decode(appFrame(name));
            assertEquals(r.action, dec.action);
            assertEquals(r.requestId, dec.requestId);
            assertEquals(r.code, dec.code);
            assertEquals(r.remainingAttempts, dec.remainingAttempts);
            assertEquals(r.retryAfterMs, dec.retryAfterMs);
            assertEquals(r.banRemainingMs, dec.banRemainingMs);
            assertEquals(r.authMethod, dec.authMethod);
        }
    }

    @Test
    void kickAndErrorVectorsRoundTrip() throws Exception {
        for (String name : new String[]{"s2c_kick_too_many_attempts", "s2c_kick_account_banned"}) {
            JsonObject d = vectors.get(name).getAsJsonObject("decoded");
            Messages.Kick k = new Messages.Kick();
            k.reason = d.get("reason").getAsInt();
            k.banRemainingMs = d.get("banRemainingMs").getAsLong();
            assertArrayEquals(appFrame(name), k.encode(), name);
            Messages.Kick dec = Messages.Kick.decode(appFrame(name));
            assertEquals(k.reason, dec.reason);
            assertEquals(k.banRemainingMs, dec.banRemainingMs);
        }
        for (String name : new String[]{"s2c_error_protocol_version", "s2c_error_unsupported_message", "s2c_error_invalid_state"}) {
            JsonObject d = vectors.get(name).getAsJsonObject("decoded");
            Messages.ErrorMessage e = new Messages.ErrorMessage();
            e.code = d.get("code").getAsInt();
            e.serverProtocolVersion = d.get("serverProtocolVersion").getAsInt();
            e.retryAfterMs = d.get("retryAfterMs").getAsLong();
            assertArrayEquals(appFrame(name), e.encode(), name);
            Messages.ErrorMessage dec = Messages.ErrorMessage.decode(appFrame(name));
            assertEquals(e.code, dec.code);
            assertEquals(e.serverProtocolVersion, dec.serverProtocolVersion);
            assertEquals(e.retryAfterMs, dec.retryAfterMs);
        }
    }

    @Test
    void clientHelloAndModeSwitchRoundTrip() throws Exception {
        JsonObject d = vectors.get("c2s_client_hello").getAsJsonObject("decoded");
        Messages.ClientHello h = new Messages.ClientHello();
        h.locale = d.get("locale").getAsString();
        h.preferredUiMode = d.get("preferredUiMode").getAsInt();
        h.clientModVersion = d.get("clientModVersion").getAsString();
        assertArrayEquals(appFrame("c2s_client_hello"), h.encode());
        Messages.ClientHello dec = Messages.ClientHello.decode(appFrame("c2s_client_hello"));
        assertEquals(h.locale, dec.locale);
        assertEquals(h.preferredUiMode, dec.preferredUiMode);
        assertEquals(h.clientModVersion, dec.clientModVersion);

        JsonObject ms = vectors.get("c2s_mode_switch_chat").getAsJsonObject("decoded");
        Messages.ModeSwitch sw = new Messages.ModeSwitch();
        sw.requestedMode = ms.get("requestedMode").getAsInt();
        assertArrayEquals(appFrame("c2s_mode_switch_chat"), sw.encode());
        assertEquals(2, Messages.ModeSwitch.decode(appFrame("c2s_mode_switch_chat")).requestedMode);
    }

    @Test
    void authSubmitVectorRoundTrips() throws Exception {
        JsonObject d = vectors.get("c2s_auth_submit_login").getAsJsonObject("decoded");
        Messages.AuthSubmit s = new Messages.AuthSubmit();
        s.requestId = Long.parseUnsignedLong(d.get("requestIdHex").getAsString(), 16);
        s.rsaCiphertext = CryptoUtil.unhex(d.get("rsaCiphertextHex").getAsString());
        s.iv = CryptoUtil.unhex(d.get("ivHex").getAsString());
        s.ciphertext = CryptoUtil.unhex(d.get("ciphertextAndTagHex").getAsString());
        byte[] built = s.encode();
        assertArrayEquals(appFrame("c2s_auth_submit_login"), built);
        assertLengths("c2s_auth_submit_login", built, wire("c2s_auth_submit_login"));
        Messages.AuthSubmit dec = Messages.AuthSubmit.decode(appFrame("c2s_auth_submit_login"));
        assertEquals(s.requestId, dec.requestId);
        assertArrayEquals(s.rsaCiphertext, dec.rsaCiphertext);
        assertArrayEquals(s.iv, dec.iv);
        assertArrayEquals(s.ciphertext, dec.ciphertext);
    }

    @Test
    void allWireFramesPrependMessageTypeDiscriminator() {
        for (Map.Entry<String, JsonObject> e : vectors.entrySet()) {
            String name = e.getKey();
            JsonObject v = e.getValue();
            byte[] app = appFrame(name);
            byte[] w = wire(name);
            assertEquals(v.get("appFrameLen").getAsInt(), app.length, name);
            assertEquals(v.get("wireLen").getAsInt(), w.length, name);
            assertEquals(0x55, app[0] & 0xff, name + " magic U");
            assertEquals(0x4c, app[1] & 0xff, name + " magic L");
            assertEquals(0x47, app[2] & 0xff, name + " magic G");
            assertEquals(0x4e, app[3] & 0xff, name + " magic N");
            assertEquals(0x0001, ((app[4] & 0xff) << 8) | (app[5] & 0xff), name + " version");
            assertEquals(v.get("messageType").getAsInt(), app[6] & 0xff, name + " type");
            assertEquals(app[6], w[0], name + " discriminator");
            assertArrayEquals(app, Wire.stripDiscriminator(w), name + " strip discriminator");
            assertArrayEquals(w, Wire.withDiscriminator(app[6] & 0xff, app), name + " add discriminator");
        }
    }

    @Test
    void authResultAllowlistFollowsErrata() {
        // AR allowed = {0..8, 10..24, 27..29, 33, 36, 37}; 25/26 KICK-only; 30/31/32/34/35 absent.
        for (int c = 0; c <= 37; c++) {
            boolean expected = (c <= 8) || (c >= 10 && c <= 24) || (c >= 27 && c <= 29) || c == 33 || c == 36 || c == 37;
            assertEquals(expected, Protocol.isAllowedAuthResultCode(c), "AR allowlist code " + c);
        }
        assertFalse(Protocol.isAllowedAuthResultCode(25));
        assertFalse(Protocol.isAllowedAuthResultCode(26));
        assertTrue(Protocol.isKickReason(25));
        assertTrue(Protocol.isKickReason(26));
        assertFalse(Protocol.isAllowedAuthResultCode(30));
        assertFalse(Protocol.isAllowedAuthResultCode(31));
        assertFalse(Protocol.isAllowedAuthResultCode(32));
        assertFalse(Protocol.isAllowedAuthResultCode(34));
        assertFalse(Protocol.isAllowedAuthResultCode(35));
        assertEquals(30, countAllowed());
    }

    private static int countAllowed() {
        int n = 0;
        for (int c = 0; c <= 37; c++) {
            if (Protocol.isAllowedAuthResultCode(c)) {
                n++;
            }
        }
        return n;
    }

    @Test
    void malformedAuthSubmitVectorsAreRejectedAsBadRequest() {
        JsonArray negs = root.getAsJsonArray("negativeVectors");
        for (JsonElement e : negs) {
            JsonObject n = e.getAsJsonObject();
            String name = n.get("name").getAsString();
            if (!name.equals("auth_submit_ciphertext_len_mismatch") && !name.equals("auth_submit_rsa_len_not_256")) {
                continue;
            }
            byte[] w = CryptoUtil.unhex(n.get("wireHex").getAsString());
            byte[] app = Wire.stripDiscriminator(w);
            Messages.BadFrame bf = assertThrows(Messages.BadFrame.class, () -> Messages.AuthSubmit.decode(app), name);
            assertEquals(Messages.Kind.MALFORMED, bf.kind, name);
            assertTrue(bf.hasRequestId, name + " must expose readable clear requestId for AR(18)");
        }
    }

    @Test
    void headerVersionMismatchIsClassifiedSeparately() {
        byte[] app = appFrame("c2s_client_hello").clone();
        app[4] = 0;
        app[5] = 2;
        Messages.BadFrame bf = assertThrows(Messages.BadFrame.class, () -> Messages.ClientHello.decode(app));
        assertEquals(Messages.Kind.VERSION_MISMATCH, bf.kind);
    }

    @Test
    void trailingBytesAreRejected() {
        byte[] good = appFrame("s2c_mode_state");
        byte[] longer = new byte[good.length + 1];
        System.arraycopy(good, 0, longer, 0, good.length);
        longer[good.length] = 0;
        Messages.BadFrame bf = assertThrows(Messages.BadFrame.class, () -> Messages.ModeState.decode(longer));
        assertEquals(Messages.Kind.MALFORMED, bf.kind);
    }

    @Test
    void resultCodesAndConstantsMatchContract() {
        assertEquals(1, Protocol.VERSION);
        assertEquals("ULGN", new String(Protocol.MAGIC, StandardCharsets.US_ASCII));
        assertEquals("unilogin:auth:v1", new String(Protocol.AAD_LABEL, StandardCharsets.US_ASCII));
        assertEquals(75, Protocol.HARD_CHARSET.length());
        assertEquals(75, Protocol.HARD_CHARSET.chars().distinct().count());
        assertEquals("unilogin_", "unilogin_");
        assertEquals(37, Protocol.ERR_RESTORE_FAILED);
        assertEquals("ERR_NONCE_REPLAYED", Protocol.resultName(16));
        assertEquals("ERR_PROTOCOL_VIOLATION", Protocol.resultName(31));
        assertArrayEquals(
                new byte[]{0x75, 0x6E, 0x69, 0x6C, 0x6F, 0x67, 0x69, 0x6E, 0x3A, 0x61, 0x75, 0x74, 0x68, 0x3A, 0x76, 0x31},
                Protocol.AAD_LABEL);
    }
}
