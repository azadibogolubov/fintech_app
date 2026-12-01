package com.example.aep.core;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;
import java.util.HexFormat;

/** SHA-256, HMAC-SHA256 pseudonyms and Ed25519 (JDK 15+). No external dependencies. */
public final class Crypto {
    private Crypto() {}

    public static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return "sha256:" + HexFormat.of().formatHex(d);
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static String hmac(String salt, String data) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(salt.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "hmac:" + HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static KeyPair newKey() {
        try { return KeyPairGenerator.getInstance("Ed25519").generateKeyPair(); }
        catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static String sign(PrivateKey k, String msg) {
        try {
            var s = Signature.getInstance("Ed25519");
            s.initSign(k);
            s.update(msg.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(s.sign());
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    public static boolean verify(PublicKey k, String msg, String sigB64) {
        if (k == null || sigB64 == null) return false;
        try {
            var s = Signature.getInstance("Ed25519");
            s.initVerify(k);
            s.update(msg.getBytes(StandardCharsets.UTF_8));
            return s.verify(Base64.getDecoder().decode(sigB64));
        } catch (GeneralSecurityException | IllegalArgumentException e) { return false; }
    }
}
