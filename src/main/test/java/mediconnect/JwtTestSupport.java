package com.mediconnect;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Synthetic keys and tokens for tests. Keys are generated per JVM run; nothing secret is stored in the repository. */
final class JwtTestSupport {

    static final String ISSUER = "https://idp.mediconnect.test";
    static final String AUDIENCE = "mediconnect-api";
    /** 32 synthetic bytes, base64; test only. */
    static final String PHI_KEY = Base64.getEncoder().encodeToString("synthetic-test-phi-key-32-bytes!".getBytes());
    static final String CURSOR_SECRET = "test-only-cursor-secret-0123456789abcdef";
    static final KeyPair TRUSTED = generate();
    static final KeyPair UNTRUSTED = generate();

    private JwtTestSupport() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("mediconnect.security.jwt.issuer", () -> ISSUER);
        registry.add("mediconnect.security.jwt.audience", () -> AUDIENCE);
        registry.add("mediconnect.security.jwt.public-key",
                () -> Base64.getEncoder().encodeToString(TRUSTED.getPublic().getEncoded()));
        registry.add("mediconnect.analytics.cursor-secret", () -> CURSOR_SECRET);
        registry.add("mediconnect.security.phi-key", () -> PHI_KEY);
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Mutable claim set that starts valid; tests change or remove one claim at a time. */
    static final class Claims {
        final Map<String, Object> values = new LinkedHashMap<>();

        Claims(String role, String subject, UUID clinicId, String scope) {
            Instant now = Instant.now();
            values.put("iss", ISSUER);
            values.put("aud", AUDIENCE);
            values.put("sub", subject);
            values.put("exp", now.plusSeconds(600));
            values.put("iat", now.minusSeconds(5));
            values.put("nbf", now.minusSeconds(5));
            values.put("clinic_id", clinicId.toString());
            values.put("role", role);
            values.put("scope", scope);
        }

        Claims with(String name, Object value) {
            values.put(name, value);
            return this;
        }

        Claims without(String name) {
            values.remove(name);
            return this;
        }

        JWTClaimsSet build() {
            JWTClaimsSet.Builder b = new JWTClaimsSet.Builder();
            values.forEach((name, value) -> {
                switch (name) {
                    case "exp" -> b.expirationTime(Date.from((Instant) value));
                    case "iat" -> b.issueTime(Date.from((Instant) value));
                    case "nbf" -> b.notBeforeTime(Date.from((Instant) value));
                    case "iss" -> b.issuer((String) value);
                    case "sub" -> b.subject((String) value);
                    case "aud" -> b.audience((String) value);
                    default -> b.claim(name, value);
                }
            });
            return b.build();
        }

        String rs256() {
            return sign(JWSAlgorithm.RS256, TRUSTED);
        }

        String signedBy(KeyPair keys) {
            return sign(JWSAlgorithm.RS256, keys);
        }

        String sign(JWSAlgorithm algorithm, KeyPair keys) {
            try {
                SignedJWT jwt = new SignedJWT(new JWSHeader(algorithm), build());
                jwt.sign(new RSASSASigner((RSAPrivateKey) keys.getPrivate()));
                return jwt.serialize();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        /** The classic key-confusion attack: HMAC-sign using the public key bytes as the secret. */
        String hs256WithPublicKeyAsSecret() {
            try {
                SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), build());
                jwt.sign(new MACSigner(TRUSTED.getPublic().getEncoded()));
                return jwt.serialize();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        String algNone() {
            return new PlainJWT(build()).serialize();
        }
    }
}
