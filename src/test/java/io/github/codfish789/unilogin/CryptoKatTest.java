package io.github.codfish789.unilogin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.crypto.CryptoUtil;
import io.github.codfish789.unilogin.protocol.Messages;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.protocol.Wire;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import static org.junit.jupiter.api.Assertions.*;

/** Crypto KAT tests: RSA-OAEP-SHA-256(MGF1-SHA-256), AES-128-GCM, AAD, full AuthSubmit vector. */
class CryptoKatTest {
    private static JsonObject crypto;
    private static JsonObject submitDecoded;
    private static byte[] submitWire;

    @BeforeAll
    static void load() throws Exception {
        String path = System.getProperty("unilogin.vectors");
        if (path == null) {
            path = "src/test/resources/protocol-vectors.json";
        }
        JsonObject root = JsonParser.parseString(Files.readString(Path.of(path), StandardCharsets.UTF_8)).getAsJsonObject();
        crypto = root.getAsJsonObject("crypto");
        for (JsonElement e : root.getAsJsonArray("vectors")) {
            JsonObject v = e.getAsJsonObject();
            if ("c2s_auth_submit_login".equals(v.get("name").getAsString())) {
                submitDecoded = v.getAsJsonObject("decoded");
                submitWire = CryptoUtil.unhex(v.get("wireHex").getAsString());
            }
        }
        assertNotNull(submitDecoded);
    }

    private static RSAPrivateKey privateKey() {
        return CryptoUtil.parseRsaPrivateKeyPkcs8(CryptoUtil.unbase64(
                crypto.getAsJsonObject("rsa").get("testOnlyPrivateKeyPkcs8Base64").getAsString()));
    }

    private static RSAPublicKey publicKey() {
        return CryptoUtil.parseRsaPublicKey(CryptoUtil.unbase64(
                crypto.getAsJsonObject("rsa").get("testOnlyPublicKeySpkiDerBase64").getAsString()));
    }

    @Test
    void publicKeyVectorHasExpectedLengthAndRsaBits() {
        byte[] der = CryptoUtil.unbase64(crypto.getAsJsonObject("rsa").get("testOnlyPublicKeySpkiDerBase64").getAsString());
        assertEquals(294, der.length);
        RSAPublicKey k = CryptoUtil.parseRsaPublicKey(der);
        assertEquals(2048, k.getModulus().bitLength());
        assertEquals(65537, k.getPublicExponent().intValue());
        assertArrayEquals(der, CryptoUtil.encodePublicKey(k));
        assertArrayEquals(der, publicKey().getEncoded());
    }

    @Test
    void rsaOaepKatDecryptsAesKeyWithExplicitMgf1Sha256() {
        JsonObject kat = crypto.getAsJsonObject("rsa").getAsJsonObject("kat");
        byte[] ct = CryptoUtil.unhex(kat.get("oaepCiphertextHex").getAsString());
        assertEquals(256, ct.length);
        byte[] aesKey = CryptoUtil.rsaOaepDecrypt(privateKey(), ct);
        assertEquals(16, aesKey.length);
        assertArrayEquals(CryptoUtil.unhex(kat.get("plaintextAesKeyHex").getAsString()), aesKey);
    }

    @Test
    void rsaOaepEncryptThenDecryptRoundTrips() {
        byte[] key = CryptoUtil.randomBytes(16);
        byte[] ct = CryptoUtil.rsaOaepEncrypt(publicKey(), key);
        assertEquals(256, ct.length);
        assertArrayEquals(key, CryptoUtil.rsaOaepDecrypt(privateKey(), ct));
        byte[] other = CryptoUtil.randomBytes(16);
        assertArrayEquals(other, CryptoUtil.rsaOaepDecrypt(privateKey(), CryptoUtil.rsaOaepEncrypt(publicKey(), other)));
    }

    @Test
    void rsaCiphertextBitflipFails() {
        byte[] ct = CryptoUtil.unhex(crypto.getAsJsonObject("rsa").getAsJsonObject("kat").get("oaepCiphertextHex").getAsString());
        ct[10] ^= 0x01;
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.rsaOaepDecrypt(privateKey(), ct));
    }

    @Test
    void defaultMgf1Sha1MustNotDecryptKat() throws Exception {
        // SunJCE default for OAEPWithSHA-256AndMGF1Padding uses MGF1-SHA1; it must reject the KAT.
        byte[] ct = CryptoUtil.unhex(crypto.getAsJsonObject("rsa").getAsJsonObject("kat").get("oaepCiphertextHex").getAsString());
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, privateKey());
        assertThrows(Exception.class, () -> cipher.doFinal(ct));
        // ... while the explicit SHA-256 MGF1 spec works
        Cipher ok = Cipher.getInstance("RSA/ECB/OAEPPadding");
        ok.init(Cipher.DECRYPT_MODE, privateKey(), new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        assertEquals(16, ok.doFinal(ct).length);
    }

    @Test
    void aesGcmKatEncryptsAndDecrypts() {
        JsonObject kat = crypto.getAsJsonObject("aesGcm").getAsJsonObject("kat");
        byte[] key = CryptoUtil.unhex(kat.get("keyHex").getAsString());
        byte[] iv = CryptoUtil.unhex(kat.get("ivHex").getAsString());
        byte[] aad = CryptoUtil.unhex(kat.get("aadHex").getAsString());
        byte[] pt = CryptoUtil.unhex(kat.get("plaintextHex").getAsString());
        byte[] expected = CryptoUtil.unhex(kat.get("ciphertextAndTagHex").getAsString());
        assertEquals(12, iv.length);
        assertEquals(16, key.length);
        assertEquals(24, aad.length);
        assertEquals(67, expected.length);
        byte[] out = CryptoUtil.aesGcmEncrypt(key, iv, aad, pt);
        assertArrayEquals(expected, out);
        assertArrayEquals(pt, CryptoUtil.aesGcmDecrypt(key, iv, aad, out));
        assertArrayEquals(CryptoUtil.aad(Long.parseUnsignedLong(kat.get("requestIdHex").getAsString(), 16)), aad);
    }

    @Test
    void aesGcmRejectsTamperedAadCiphertextTagAndIv() {
        JsonObject kat = crypto.getAsJsonObject("aesGcm").getAsJsonObject("kat");
        byte[] key = CryptoUtil.unhex(kat.get("keyHex").getAsString());
        byte[] iv = CryptoUtil.unhex(kat.get("ivHex").getAsString());
        byte[] aad = CryptoUtil.unhex(kat.get("aadHex").getAsString());
        byte[] ct = CryptoUtil.unhex(kat.get("ciphertextAndTagHex").getAsString());

        byte[] badAad = aad.clone();
        badAad[23] ^= 0x01;
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.aesGcmDecrypt(key, iv, badAad, ct));
        byte[] badCt = ct.clone();
        badCt[0] ^= 0x01;
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.aesGcmDecrypt(key, iv, aad, badCt));
        byte[] badTag = ct.clone();
        badTag[badTag.length - 1] ^= 0x01;
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.aesGcmDecrypt(key, iv, aad, badTag));
        byte[] badIv = iv.clone();
        badIv[0] ^= 0x01;
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.aesGcmDecrypt(key, badIv, aad, ct));
    }

    @Test
    void fullAuthSubmitVectorDecryptsToExpectedPlaintext() throws Exception {
        Messages.AuthSubmit sub = Messages.AuthSubmit.decode(Wire.stripDiscriminator(submitWire));
        assertEquals(0x1122334455667788L, sub.requestId);
        byte[] aesKey = CryptoUtil.rsaOaepDecrypt(privateKey(), sub.rsaCiphertext);
        assertEquals(16, aesKey.length);
        byte[] pt = CryptoUtil.aesGcmDecrypt(aesKey, sub.iv, CryptoUtil.aad(sub.requestId), sub.ciphertext);
        assertArrayEquals(CryptoUtil.unhex(submitDecoded.get("plaintextHex").getAsString()), pt);
        Messages.AuthPlaintext p = Messages.AuthPlaintext.decode(pt);
        assertArrayEquals(CryptoUtil.unhex(submitDecoded.get("nonceHex").getAsString()), p.nonce);
        assertEquals(sub.requestId, p.requestId);
        assertEquals(Protocol.ACTION_LOGIN, p.action);
        assertEquals("TestUser", p.username);
        assertEquals("TestPass_123!@#", p.password);
        assertEquals(15, p.passwordBytes.length);
        // Re-encode the plaintext exactly
        assertArrayEquals(pt, p.encode());
    }

    @Test
    void authSubmitVectorEncryptsToIdenticalCiphertextWithFixedKeyAndIv() {
        byte[] key = CryptoUtil.unhex("000102030405060708090a0b0c0d0e0f");
        byte[] iv = CryptoUtil.unhex("a0a1a2a3a4a5a6a7a8a9aaab");
        long requestId = 0x1122334455667788L;
        byte[] nonce = CryptoUtil.unhex("00112233445566778899aabbccddeeff");
        Messages.AuthPlaintext p = new Messages.AuthPlaintext();
        p.nonce = nonce;
        p.requestId = requestId;
        p.action = 1;
        p.username = "TestUser";
        p.password = "TestPass_123!@#";
        byte[] pt = p.encode();
        byte[] ct = CryptoUtil.aesGcmEncrypt(key, iv, CryptoUtil.aad(requestId), pt);
        assertArrayEquals(CryptoUtil.unhex(submitDecoded.get("ciphertextAndTagHex").getAsString()), ct);
        Messages.AuthSubmit s = new Messages.AuthSubmit();
        s.requestId = requestId;
        s.rsaCiphertext = CryptoUtil.unhex(submitDecoded.get("rsaCiphertextHex").getAsString());
        s.iv = iv;
        s.ciphertext = ct;
        byte[] wire = Wire.withDiscriminator(Protocol.C2S_AUTH_SUBMIT, s.encode());
        assertArrayEquals(submitWire, wire);
    }

    @Test
    void plaintextFieldLimitsAreEnforced() {
        // passwordLen > 128 or usernameLen == 0 are structural errors
        byte[] base = Messages.AuthPlaintext.encodeRaw(CryptoUtil.unhex("00112233445566778899aabbccddeeff"),
                1L, 1, "Alice".getBytes(StandardCharsets.UTF_8), new byte[0]);
        assertEquals(28 + 5, base.length);
        assertDoesNotThrow(() -> Messages.AuthPlaintext.decode(base));
        byte[] tooLong = new byte[205];
        assertThrows(Messages.BadFrame.class, () -> Messages.AuthPlaintext.decode(tooLong));
        // non-ASCII password is valid UTF-8 and decodes (policy layer rejects it with ERR_PASSWORD_CHARSET)
        byte[] nonAscii = Messages.AuthPlaintext.encodeRaw(CryptoUtil.unhex("00112233445566778899aabbccddeeff"),
                1L, 2, "Alice".getBytes(StandardCharsets.UTF_8), "\u4e2d\u6587".getBytes(StandardCharsets.UTF_8));
        assertDoesNotThrow(() -> Messages.AuthPlaintext.decode(nonAscii));
        // invalid UTF-8 in password bytes is a structural BAD_REQUEST
        byte[] invalid = Messages.AuthPlaintext.encodeRaw(CryptoUtil.unhex("00112233445566778899aabbccddeeff"),
                1L, 2, "Alice".getBytes(StandardCharsets.UTF_8), new byte[]{(byte) 0xff, (byte) 0xfe});
        assertThrows(Messages.BadFrame.class, () -> Messages.AuthPlaintext.decode(invalid));
    }

    @Test
    void aadIsLabelPlusRequestIdBigEndian() {
        byte[] aad = CryptoUtil.aad(0x1122334455667788L);
        assertEquals(24, aad.length);
        assertEquals("756e696c6f67696e3a617574683a76311122334455667788", CryptoUtil.hex(aad));
    }

    @Test
    void rsaPublicKeyValidationRejectsWrongKeys() throws Exception {
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.parseRsaPublicKey(new byte[]{1, 2, 3}));
        java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("RSA");
        g.initialize(1024);
        byte[] small = g.generateKeyPair().getPublic().getEncoded();
        assertThrows(CryptoUtil.CryptoException.class, () -> CryptoUtil.parseRsaPublicKey(small));
        // Valid 2048-bit key accepted
        assertDoesNotThrow(() -> CryptoUtil.parseRsaPublicKey(publicKey().getEncoded()));
        assertDoesNotThrow(() -> KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(publicKey().getEncoded())));
        assertDoesNotThrow(() -> KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(privateKey().getEncoded())));
    }
}
