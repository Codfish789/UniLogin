package io.github.codfish789.unilogin.core.protocol;


import io.github.codfish789.unilogin.testutil.J8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.github.codfish789.unilogin.core.crypto.AuthSubmitCrypto;
import io.github.codfish789.unilogin.core.crypto.Crypto;
import io.github.codfish789.unilogin.core.util.Bytes;

import org.junit.jupiter.api.Test;

/** Contract vector test: every appFrame/wire in protocol-vectors.json must validate and re-encode identically. */
class ProtocolVectorsTest {
    private static JsonObject vectors() throws Exception {
        String text = J8.readString(J8.path("src/test/resources/protocol-vectors.json"), StandardCharsets.UTF_8);
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void allVectorsRoundTripByteExactly() throws Exception {
        JsonObject root = vectors();
        JsonArray list = root.getAsJsonArray("vectors");
        assertEquals(16, list.size(), "expected 16 protocol vectors");
        int checked = 0;
        for (JsonElement el : list) {
            JsonObject v = el.getAsJsonObject();
            String name = v.get("name").getAsString();
            int type = v.get("messageType").getAsInt();
            int disc = v.get("discriminator").getAsInt();
            assertEquals(type, disc, name + ": discriminator must equal messageType");
            byte[] app = Bytes.unhex(v.get("appFrameHex").getAsString());
            byte[] wire = Bytes.unhex(v.get("wireHex").getAsString());
            assertEquals(v.get("appFrameLen").getAsInt(), app.length, name + " appFrameLen");
            assertEquals(v.get("wireLen").getAsInt(), wire.length, name + " wireLen");
            assertEquals(type, wire[0] & 0xff, name + " wire discriminator");
            assertArrayEquals(app, java.util.Arrays.copyOfRange(wire, 1, wire.length), name + " wire = disc || appFrame");
            assertEquals(ProtocolCodec.HeaderStatus.OK, ProtocolCodec.checkHeader(app, type), name + " header");
            byte[] reencoded;
            switch (type) {
                case Protocol.S2C_AUTH_CHALLENGE: {
                    Messages.Challenge c = ProtocolCodec.parseChallenge(app);
                    reencoded = ProtocolCodec.challenge(c.nonce, c.rsaPublicKeyDer, c.defaultUiMode, c.challengeTtlSeconds,
                            c.authTimeoutSeconds, c.remainingAttempts, c.minPasswordLength, c.maxPasswordLength,
                            c.whitelistRegex, c.title, c.welcome);
                    break;
                }
                case Protocol.S2C_MODE_STATE: {
                    Messages.ModeState m = ProtocolCodec.parseModeState(app);
                    reencoded = ProtocolCodec.modeState(m.mode, m.guiOpen, m.reason, m.remainingAuthTimeoutSeconds);
                    break;
                }
                case Protocol.S2C_OPEN_GUI: {
                    Messages.OpenGui o = ProtocolCodec.parseOpenGui(app);
                    reencoded = ProtocolCodec.openGui(o.form, o.remainingAuthTimeoutSeconds, o.reason);
                    break;
                }
                case Protocol.S2C_AUTH_RESULT: {
                    Messages.AuthResult r = ProtocolCodec.parseAuthResult(app);
                    reencoded = ProtocolCodec.authResult(r.action, r.requestId, r.code, r.remainingAttempts,
                            r.retryAfterMs, r.banRemainingMs, r.authMethod);
                    break;
                }
                case Protocol.S2C_KICK: {
                    Messages.Kick k = ProtocolCodec.parseKick(app);
                    reencoded = ProtocolCodec.kick(k.reason, k.banRemainingMs);
                    break;
                }
                case Protocol.S2C_ERROR: {
                    Messages.Error e = ProtocolCodec.parseError(app);
                    reencoded = ProtocolCodec.error(e.code, e.serverProtocolVersion, e.retryAfterMs);
                    break;
                }
                case Protocol.C2S_CLIENT_HELLO: {
                    Messages.ClientHello h = ProtocolCodec.parseClientHello(app);
                    reencoded = ProtocolCodec.clientHello(h.locale, h.preferredUiMode, h.clientModVersion);
                    break;
                }
                case Protocol.C2S_MODE_SWITCH: {
                    Messages.ModeSwitch m = ProtocolCodec.parseModeSwitch(app);
                    reencoded = ProtocolCodec.modeSwitch(m.requestedMode);
                    break;
                }
                case Protocol.C2S_AUTH_SUBMIT: {
                    Messages.AuthSubmit a = ProtocolCodec.parseAuthSubmit(app);
                    reencoded = ProtocolCodec.authSubmit(a.requestId, a.rsaCiphertext, a.iv, a.ciphertext);
                    break;
                }
                default:
                    throw new AssertionError("unexpected type " + type);
            }
            assertArrayEquals(app, reencoded, name + " re-encode");
            checked++;
        }
        assertEquals(16, checked);
    }

    @Test
    void authSubmitVectorPlaintextAndAadMatchCrypto() throws Exception {
        JsonObject root = vectors();
        JsonObject vector = null;
        for (JsonElement el : root.getAsJsonArray("vectors")) {
            JsonObject v = el.getAsJsonObject();
            if ("c2s_auth_submit_login".equals(v.get("name").getAsString())) {
                vector = v;
                break;
            }
        }
        assertNotNull(vector);
        JsonObject d = vector.getAsJsonObject("decoded");
        byte[] nonce = Bytes.unhex(d.get("nonceHex").getAsString());
        long rid = Long.parseUnsignedLong(d.get("requestIdHex").getAsString(), 16);
        int action = d.get("action").getAsInt();
        String username = d.get("username").getAsString();
        String password = d.get("password").getAsString();
        byte[] plaintext = AuthSubmitCrypto.buildPlaintext(nonce, rid, action, username,
                password.getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(Bytes.unhex(d.get("plaintextHex").getAsString()), plaintext, "plaintext layout");
        assertArrayEquals(Bytes.unhex(d.get("aadHex").getAsString()), Crypto.aad(rid), "AAD = label || requestId");
        assertEquals(24, Crypto.aad(rid).length);
        byte[] reencrypted = ProtocolCodec.authSubmit(rid,
                Bytes.unhex(d.get("rsaCiphertextHex").getAsString()),
                Bytes.unhex(d.get("ivHex").getAsString()),
                Bytes.unhex(d.get("ciphertextAndTagHex").getAsString()));
        assertArrayEquals(Bytes.unhex(vector.get("appFrameHex").getAsString()), reencrypted);
        // Server-side parse must recover the exact fields (guards the decrypt/parse boundary).
        AuthSubmitCrypto.Opened opened = AuthSubmitCrypto.parsePlaintext(plaintext, rid);
        assertEquals(action, opened.action);
        assertEquals(username, opened.username);
        assertEquals(password, new String(opened.password, StandardCharsets.UTF_8));
        opened.wipe();
        assertArrayEquals(new byte[password.length()], opened.password, "wipe must zero the password buffer");
    }

    @Test
    void headerValidationDistinguishesVersionMismatchAndMalformed() throws Exception {
        JsonObject root = vectors();
        JsonObject first = root.getAsJsonArray("vectors").get(0).getAsJsonObject();
        byte[] app = Bytes.unhex(first.get("appFrameHex").getAsString());
        byte[] badMagic = app.clone();
        badMagic[0] = 0;
        assertEquals(ProtocolCodec.HeaderStatus.MALFORMED, ProtocolCodec.checkHeader(badMagic, 1));
        byte[] wrongVersion = app.clone();
        wrongVersion[4] = 0;
        wrongVersion[5] = 2;
        assertEquals(ProtocolCodec.HeaderStatus.VERSION_MISMATCH, ProtocolCodec.checkHeader(wrongVersion, 1));
        byte[] wrongType = app.clone();
        wrongType[6] = 2;
        assertEquals(ProtocolCodec.HeaderStatus.MALFORMED, ProtocolCodec.checkHeader(wrongType, 1));
        assertTrue(Protocol.isRegisteredType(0x13));
        assertTrue(!Protocol.isRegisteredType(0x00) && !Protocol.isRegisteredType(0x14));
    }
}
