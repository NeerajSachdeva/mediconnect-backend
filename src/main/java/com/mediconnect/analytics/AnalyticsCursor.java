package com.mediconnect.analytics;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Opaque pagination cursor: {@code base64url(lastDay) "." base64url(HMAC-SHA256)}. The MAC covers the clinic, the last
 * day and the requested range, so a cursor cannot be forged, replayed for another clinic, or reused for another range.
 */
final class AnalyticsCursor {

    private final byte[] secret;

    AnalyticsCursor(String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    String encode(UUID clinicId, LocalDate lastDay, LocalDate from, LocalDate to) {
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(lastDay.toString().getBytes(StandardCharsets.UTF_8));
        return payload + "." + sign(clinicId, payload, from, to);
    }

    /** @throws AnalyticsException INVALID_CURSOR when malformed, tampered with, or issued for another clinic/range */
    LocalDate decode(String cursor, UUID clinicId, LocalDate from, LocalDate to) {
        try {
            int dot = cursor.indexOf('.');
            if (dot < 1 || cursor.length() > 200) {
                throw new AnalyticsException("INVALID_CURSOR");
            }
            String payload = cursor.substring(0, dot);
            byte[] expected = sign(clinicId, payload, from, to).getBytes(StandardCharsets.UTF_8);
            byte[] actual = cursor.substring(dot + 1).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new AnalyticsException("INVALID_CURSOR");
            }
            return LocalDate.parse(new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8));
        } catch (AnalyticsException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AnalyticsException("INVALID_CURSOR");
        }
    }

    private String sign(UUID clinicId, String payload, LocalDate from, LocalDate to) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] tag = mac.doFinal((clinicId + "|" + payload + "|" + from + "|" + to)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(tag);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }
}
