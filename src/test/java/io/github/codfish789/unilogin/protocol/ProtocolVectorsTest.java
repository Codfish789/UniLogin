package io.github.codfish789.unilogin.protocol;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import org.junit.Assert;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Byte-level protocol conformance against the frozen contract vectors
 * {@code src/test/resources/protocol-vectors.json} (Protocol 1 wire layout, double length views,
 * crypto KAT, negative cases). Uses only the public test keys shipped in the vector file.
 */
public class ProtocolVectorsTest {

    private static JsonObject root;
    private static byte[] privateKeyPkcs8;

    @BeforeClass
    public static void load() throws Exception {
        File f = new File("src/test/resources/protocol-vectors.json");
        assertTrue("vector file missing: " + f.getAbsolutePath(), f.isFile());
        InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8);
        try {
            root = new JsonParser().parse(r).getAsJsonObject();
        } finally {
            r.close();
        }
        assertEquals(1, root.get("protocolVersion").getAsInt());
        privateKeyPkcs8 = java.util.Base64.getDecoder().decode(
                root.getAsJsonObject("crypto").getAsJsonObject("rsa")
                        .get("testOnlyPrivateKeyPkcs8Base64").getAsString());
    }

    @Test
    public void everyVectorRoundTripsAtWireAndAppFrameLevel() throws Exception {
        JsonArray vectors = root.getAsJsonArray("vectors");
        assertTrue("expected at least 16 vectors", vectors.size() >= 16);
        for (JsonElement el : vectors) {
            JsonObject v = el.getAsJsonObject();
            String name = v.get("name").getAsString();
            int disc = v.get("discriminator").getAsInt();
            int appLen = v.get("appFrameLen").getAsInt();
            int wireLen = v.get("wireLen").getAsInt();
            byte[] wire = Crypto.fromHex(v.get("wireHex").getAsString());
            byte[] app = Crypto.fromHex(v.get("appFrameHex").getAsString());
            assertEquals(name + " wireLen", wireLen, wire.length);
            assertEquals(name + " appFrameLen", appLen, app.length);
            assertEquals(name + " wireLen=1+appFrameLen", wireLen, appLen + 1);
            assertEquals(name + " discriminator", disc, wire[0] & 0xFF);
            assertArrayEquals(name + " wire=disc||app", app, Arrays.copyOfRange(wire, 1, wire.length));

            Frames.FrameMessage msg = Frames.decodeWire(wire);
            assertNotNull(name, msg);
            assertEquals(name + " type", v.get("messageType").getAsInt(), msg.type());
            assertArrayEquals(name + " re-encode appFrame", app, Frames.encodeAppFrame(msg));
            assertArrayEquals(name + " toWire", wire, Frames.toWire(msg));
            Frames.FrameMessage appDecoded = Frames.decodeAppFrame(app);
            assertArrayEquals(name + " appFrame decode/re-encode", app, Frames.encodeAppFrame(appDecoded));
            checkDecoded(name, msg, v.getAsJsonObject("decoded"));
        }
    }

    private void checkDecoded(String name, Frames.FrameMessage msg, JsonObject d) {
        if (msg instanceof Frames.Challenge) {
            Frames.Challenge c = (Frames.Challenge) msg;
            assertArrayEquals(Crypto.fromHex(d.get("nonceHex").getAsString()), c.nonce);
            byte[] pub = java.util.Base64.getDecoder().decode(d.get("rsaPublicKeyDerBase64").getAsString());
            assertArrayEquals(pub, c.rsaPublicKeyDer);
            assertEquals(d.get("rsaPublicKeyLen").getAsInt(), c.rsaPublicKeyDer.length);
            assertEquals(d.get("defaultUiMode").getAsInt(), c.defaultUiMode);
            assertEquals(d.get("challengeTtlSeconds").getAsInt(), c.challengeTtlSeconds);
            assertEquals(d.get("authTimeoutSeconds").getAsInt(), c.authTimeoutSeconds);
            assertEquals(d.get("remainingAttempts").getAsInt(), c.remainingAttempts);
            assertEquals(d.get("minPasswordLength").getAsInt(), c.minPasswordLength);
            assertEquals(d.get("maxPasswordLength").getAsInt(), c.maxPasswordLength);
            assertEquals(d.get("whitelistRegex").getAsString(), c.whitelistRegex);
            assertEquals(d.get("title").getAsString(), c.title);
            assertEquals(d.get("welcome").getAsString(), c.welcome);
        } else if (msg instanceof Frames.ModeState) {
            Frames.ModeState m = (Frames.ModeState) msg;
            assertEquals(d.get("mode").getAsInt(), m.mode);
            assertEquals(d.get("guiOpen").getAsInt(), m.guiOpen ? 1 : 0);
            assertEquals(d.get("reason").getAsInt(), m.reason);
            assertEquals(d.get("remainingAuthTimeoutSeconds").getAsInt(), m.remainingAuthTimeoutSeconds);
        } else if (msg instanceof Frames.OpenGui) {
            Frames.OpenGui m = (Frames.OpenGui) msg;
            assertEquals(d.get("form").getAsInt(), m.form);
            assertEquals(d.get("remainingAuthTimeoutSeconds").getAsInt(), m.remainingAuthTimeoutSeconds);
            assertEquals(d.get("reason").getAsInt(), m.reason);
        } else if (msg instanceof Frames.AuthResult) {
            Frames.AuthResult m = (Frames.AuthResult) msg;
            assertEquals(d.get("action").getAsInt(), m.action);
            assertEquals(d.get("requestIdHex").getAsString(), Long.toHexString(m.requestId));
            assertEquals(d.get("code").getAsInt(), m.code.code());
            assertEquals(d.get("remainingAttempts").getAsInt(), m.remainingAttempts);
            assertEquals(d.get("retryAfterMs").getAsInt(), m.retryAfterMs);
            assertEquals(d.get("banRemainingMs").getAsLong(), m.banRemainingMs);
            assertEquals(d.get("authMethod").getAsInt(), m.authMethod);
        } else if (msg instanceof Frames.Kick) {
            Frames.Kick m = (Frames.Kick) msg;
            assertEquals(d.get("reason").getAsInt(), m.reason.code());
            assertEquals(d.get("banRemainingMs").getAsLong(), m.banRemainingMs);
        } else if (msg instanceof Frames.ErrorMessage) {
            Frames.ErrorMessage m = (Frames.ErrorMessage) msg;
            assertEquals(d.get("code").getAsInt(), m.code.code());
            assertEquals(d.get("serverProtocolVersion").getAsInt(), m.serverProtocolVersion);
            assertEquals(d.get("retryAfterMs").getAsInt(), m.retryAfterMs);
        } else if (msg instanceof Frames.ClientHello) {
            Frames.ClientHello m = (Frames.ClientHello) msg;
            assertEquals(d.get("locale").getAsString(), m.locale);
            assertEquals(d.get("preferredUiMode").getAsInt(), m.preferredUiMode);
            assertEquals(d.get("clientModVersion").getAsString(), m.clientModVersion);
        } else if (msg instanceof Frames.ModeSwitch) {
            assertEquals(d.get("requestedMode").getAsInt(), ((Frames.ModeSwitch) msg).requestedMode);
        } else if (msg instanceof Frames.AuthSubmit) {
            Frames.AuthSubmit m = (Frames.AuthSubmit) msg;
            assertEquals(d.get("requestIdHex").getAsString(), Long.toHexString(m.requestId));
            assertEquals(d.get("rsaCiphertextLen").getAsInt(), m.rsaCiphertext.length);
            assertArrayEquals(Crypto.fromHex(d.get("rsaCiphertextHex").getAsString()), m.rsaCiphertext);
            assertArrayEquals(Crypto.fromHex(d.get("ivHex").getAsString()), m.iv);
            assertEquals(d.get("ciphertextLen").getAsInt(), m.ciphertext.length);
            assertArrayEquals(Crypto.fromHex(d.get("ciphertextAndTagHex").getAsString()), m.ciphertext);
        } else {
            fail("unexpected message class for " + name);
        }
    }

    @Test
    public void rsaPublicKeyKATAndOaepPolicy() throws Exception {
        JsonObject rsa = root.getAsJsonObject("crypto").getAsJsonObject("rsa");
        byte[] der = Crypto.fromHex(rsa.get("testOnlyPublicKeySpkiDerHex").getAsString());
        assertEquals(rsa.get("testOnlyPublicKeySpkiDerLength").getAsInt(), der.length);
        assertEquals(rsa.get("testOnlyPublicKeySpkiDerSha256Hex").getAsString(), Crypto.sha256Hex(der));
        RSAPublicKey pub = Crypto.parseRsaPublicKey(der);
        assertEquals(2048, pub.getModulus().bitLength());
        assertEquals(65537, pub.getPublicExponent().intValue());
        assertArrayEquals(der, Crypto.publicKeyDer(pub));

        JsonObject kat = rsa.getAsJsonObject("kat");
        byte[] aesKey = Crypto.fromHex(kat.get("plaintextAesKeyHex").getAsString());
        byte[] ct = Crypto.fromHex(kat.get("oaepCiphertextHex").getAsString());
        RSAPrivateKey priv = privateKey();
        byte[] dec = Crypto.rsaDecryptAesKey(priv, ct);
        assertArrayEquals(aesKey, dec);
        Arrays.fill(dec, (byte) 0);

        // explicit OAEP-SHA-256/MGF1-SHA-256 round trip produces a valid 256-byte ciphertext
        byte[] fresh = Crypto.rsaEncryptAesKey(pub, aesKey);
        assertEquals(256, fresh.length);
        assertArrayEquals(aesKey, Crypto.rsaDecryptAesKey(priv, fresh));

        // default SunJCE OAEPWithSHA-256AndMGF1Padding (MGF1-SHA1) MUST fail on this ciphertext
        Cipher jcaDefault = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        jcaDefault.init(Cipher.DECRYPT_MODE, priv);
        try {
            jcaDefault.doFinal(ct);
            fail("default MGF1-SHA-1 parameters must not decrypt the vector ciphertext");
        } catch (GeneralSecurityException expected) {
            // expected: BadPaddingException (or equivalent)
        }

        // tampered RSA ciphertext must not decrypt
        byte[] tampered = ct.clone();
        tampered[100] ^= 0x01;
        try {
            Crypto.rsaDecryptAesKey(priv, tampered);
            fail("tampered RSA ciphertext decrypted");
        } catch (GeneralSecurityException expected) {
            // expected
        }
        // unexpected ciphertext length is rejected before any crypto
        try {
            Crypto.rsaDecryptAesKey(priv, new byte[255]);
            fail("255-byte RSA ciphertext accepted");
        } catch (GeneralSecurityException expected) {
            // expected
        }
        // oversized / non-RSA public key DER is rejected
        try {
            Crypto.parseRsaPublicKey(new byte[256]);
            fail("garbage DER accepted as RSA public key");
        } catch (GeneralSecurityException expected) {
            // expected
        }
    }

    @Test
    public void aesGcmKatAndTamperRejection() throws Exception {
        JsonObject kat = root.getAsJsonObject("crypto").getAsJsonObject("aesGcm").getAsJsonObject("kat");
        byte[] key = Crypto.fromHex(kat.get("keyHex").getAsString());
        byte[] iv = Crypto.fromHex(kat.get("ivHex").getAsString());
        byte[] aad = Crypto.fromHex(kat.get("aadHex").getAsString());
        byte[] plaintext = Crypto.fromHex(kat.get("plaintextHex").getAsString());
        byte[] expected = Crypto.fromHex(kat.get("ciphertextAndTagHex").getAsString());
        assertEquals(24, aad.length);
        assertEquals(16, key.length);
        assertEquals(12, iv.length);
        assertArrayEquals(aad, Crypto.buildAad(Long.parseUnsignedLong(kat.get("requestIdHex").getAsString(), 16)));

        byte[] ct = Crypto.aesGcmEncrypt(key, iv, plaintext, aad);
        assertArrayEquals(expected, ct);
        assertEquals(kat.get("ciphertextAndTagLength").getAsInt(), ct.length);
        assertArrayEquals(plaintext, Crypto.aesGcmDecrypt(key, iv, ct, aad));

        // AAD mismatch (different requestId)
        byte[] wrongAad = aad.clone();
        wrongAad[23] ^= 0x01;
        assertGcmFails(key, iv, ct, wrongAad);
        assertGcmFails(key, iv, ct, Crypto.buildAad(0x1122334455667789L));
        // ciphertext / tag / IV bit flips
        byte[] badCt = ct.clone();
        badCt[0] ^= 0x01;
        assertGcmFails(key, iv, badCt, aad);
        byte[] badTag = ct.clone();
        badTag[badTag.length - 1] ^= 0x01;
        assertGcmFails(key, iv, badTag, aad);
        byte[] badIv = iv.clone();
        badIv[0] ^= 0x01;
        assertGcmFails(key, badIv, ct, aad);
        // wrong key
        byte[] badKey = key.clone();
        badKey[0] ^= 0x01;
        assertGcmFails(badKey, iv, ct, aad);
        // truncated tag
        assertGcmFails(key, iv, Arrays.copyOf(ct, ct.length - 1), aad);
        // empty plaintext still produces 16-byte tag and round trips
        byte[] emptyCt = Crypto.aesGcmEncrypt(key, iv, new byte[0], aad);
        assertEquals(16, emptyCt.length);
        assertEquals(0, Crypto.aesGcmDecrypt(key, iv, emptyCt, aad).length);
    }

    private static void assertGcmFails(byte[] key, byte[] iv, byte[] ct, byte[] aad) throws Exception {
        try {
            Crypto.aesGcmDecrypt(key, iv, ct, aad);
            fail("AES-GCM accepted tampered input");
        } catch (GeneralSecurityException expected) {
            // expected: AEADBadTagException
        }
    }

    @Test
    public void authSubmitFullFrameDecryptsToKatPlaintext() throws Exception {
        JsonObject v = vector("c2s_auth_submit_login");
        JsonObject d = v.getAsJsonObject("decoded");
        assertEquals(355, v.get("wireLen").getAsInt());
        assertEquals(354, v.get("appFrameLen").getAsInt());
        byte[] wire = Crypto.fromHex(v.get("wireHex").getAsString());
        Frames.AuthSubmit msg = (Frames.AuthSubmit) Frames.decodeWire(wire);
        byte[] aesKey = Crypto.rsaDecryptAesKey(privateKey(), msg.rsaCiphertext);
        try {
            JsonObject aesKat = root.getAsJsonObject("crypto").getAsJsonObject("aesGcm").getAsJsonObject("kat");
            assertArrayEquals(Crypto.fromHex(aesKat.get("keyHex").getAsString()), aesKey);
            byte[] aad = Crypto.buildAad(msg.requestId);
            assertEquals(d.get("aadHex").getAsString(), Crypto.hex(aad));
            byte[] pt = Crypto.aesGcmDecrypt(aesKey, msg.iv, msg.ciphertext, aad);
            assertEquals(d.get("plaintextHex").getAsString(), Crypto.hex(pt));
            Frames.AuthPlaintext p = Frames.decodeAuthPlaintext(pt);
            assertNotNull(p);
            assertArrayEquals(Crypto.fromHex(d.get("nonceHex").getAsString()), p.nonce);
            assertEquals(Long.parseUnsignedLong(d.get("requestIdHex").getAsString(), 16), p.requestId);
            assertEquals(d.get("action").getAsInt(), p.action);
            assertEquals("TestUser", p.username);
            assertEquals("TestPass_123!@#", new String(p.password, StandardCharsets.UTF_8));
            assertArrayEquals(Crypto.fromHex(d.get("ciphertextAndTagHex").getAsString()),
                    Crypto.aesGcmEncrypt(aesKey, msg.iv, pt, aad));
        } finally {
            Arrays.fill(aesKey, (byte) 0);
        }
    }

    @Test
    public void malformedAuthSubmitFramesAreViolationsWithClearRequestId() {
        JsonArray neg = root.getAsJsonArray("negativeVectors");
        int checked = 0;
        for (JsonElement el : neg) {
            JsonObject n = el.getAsJsonObject();
            String name = n.get("name").getAsString();
            if (!name.equals("auth_submit_ciphertext_len_mismatch") && !name.equals("auth_submit_rsa_len_not_256")) {
                continue;
            }
            byte[] wire = Crypto.fromHex(n.get("wireHex").getAsString());
            try {
                Frames.decodeWire(wire);
                fail(name + ": malformed frame accepted");
            } catch (Frames.FrameException e) {
                assertEquals(name, ResultCode.ERR_BAD_REQUEST, e.code);
                assertTrue(name + " counts as violation", e.countViolation);
                assertTrue(name + " clear requestId readable", e.hasRequestId);
                assertEquals(0x1122334455667788L, e.requestId);
            }
            checked++;
        }
        assertEquals(2, checked);
    }

    @Test
    public void fullNegativeVectorListIsPresent() {
        JsonArray neg = root.getAsJsonArray("negativeVectors");
        assertTrue(neg.size() >= 11);
        java.util.Set<String> names = new java.util.HashSet<String>();
        for (JsonElement el : neg) {
            names.add(el.getAsJsonObject().get("name").getAsString());
        }
        assertTrue(names.contains("aes_gcm_aad_request_id_mismatch"));
        assertTrue(names.contains("aes_gcm_ciphertext_bitflip"));
        assertTrue(names.contains("aes_gcm_tag_bitflip"));
        assertTrue(names.contains("aes_gcm_iv_bitflip"));
        assertTrue(names.contains("rsa_oaep_ciphertext_bitflip"));
        assertTrue(names.contains("rsa_default_mgf1_sha1_fails"));
        assertTrue(names.contains("nonce_replay_after_consumption"));
        assertTrue(names.contains("nonce_expired"));
        assertTrue(names.contains("nonce_unknown"));
    }

    @Test
    public void wireLenAndDiscriminatorRejections() {
        byte[] good = Crypto.fromHex(vector("s2c_mode_state").get("wireHex").getAsString());

        // unregistered discriminator: silently ignored, not a violation
        byte[] unknown = good.clone();
        unknown[0] = 0x00;
        unknown[1 + 6] = 0x00;
        try {
            Assert.assertNull(Frames.decodeWire(unknown));
        } catch (Frames.FrameException e) {
            fail("unknown discriminator must be ignored: " + e.getMessage());
        }
        // registered discriminator but appFrame type differs -> violation
        byte[] mismatch = good.clone();
        mismatch[0] = 0x03;
        try {
            Frames.decodeWire(mismatch);
            fail("type/discriminator mismatch accepted");
        } catch (Frames.FrameException e) {
            assertEquals(ResultCode.ERR_BAD_REQUEST, e.code);
            assertTrue(e.countViolation);
        }
        // bad magic -> violation
        byte[] badMagic = good.clone();
        badMagic[1] ^= 0x01;
        try {
            Frames.decodeWire(badMagic);
            fail("bad magic accepted");
        } catch (Frames.FrameException e) {
            assertTrue(e.countViolation);
        }
        // protocol version mismatch -> versionMismatch, not a violation
        byte[] badVersion = good.clone();
        badVersion[5] = 0x00;
        badVersion[6] = 0x02;
        try {
            Frames.decodeWire(badVersion);
            fail("version mismatch accepted");
        } catch (Frames.FrameException e) {
            assertEquals(ResultCode.ERR_PROTOCOL_VERSION, e.code);
            assertTrue(e.versionMismatch);
            assertFalse(e.countViolation);
        }
        // trailing bytes / truncation -> violation
        byte[] trailing = Arrays.copyOf(good, good.length + 1);
        try {
            Frames.decodeWire(trailing);
            fail("trailing byte accepted");
        } catch (Frames.FrameException e) {
            assertTrue(e.countViolation);
        }
        try {
            Frames.decodeWire(Arrays.copyOf(good, good.length - 1));
            fail("truncated frame accepted");
        } catch (Frames.FrameException e) {
            assertTrue(e.countViolation);
        }
        // oversize inbound frame -> violation
        byte[] huge = new byte[4097];
        huge[0] = 0x11;
        try {
            Frames.decodeWire(huge);
            fail("oversize frame accepted");
        } catch (Frames.FrameException e) {
            assertEquals(ResultCode.ERR_BAD_REQUEST, e.code);
            assertTrue(e.countViolation);
        }
    }

    private static JsonObject vector(String name) {
        for (JsonElement el : root.getAsJsonArray("vectors")) {
            JsonObject v = el.getAsJsonObject();
            if (name.equals(v.get("name").getAsString())) {
                return v;
            }
        }
        throw new AssertionError("vector not found: " + name);
    }

    private static RSAPrivateKey privateKey() throws Exception {
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return (RSAPrivateKey) kf.generatePrivate(new PKCS8EncodedKeySpec(privateKeyPkcs8));
    }
}
