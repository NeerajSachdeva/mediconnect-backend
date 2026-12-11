package com.mediconnect.security;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Validates every claim the API depends on. The signature and algorithm are checked earlier by the decoder (RS256 with
 * one trusted key). Each failure carries a stable {@code AUTH_*} code that the entry point turns into a 401 body.
 * exp, iat, nbf, clinic_id, role, scope and sub are all REQUIRED: absence is a failure, never a default.
 */
final class JwtClaimsValidator implements OAuth2TokenValidator<Jwt> {

    static final String MISSING = "AUTH_CLAIMS_MISSING";
    static final String EXPIRED = "AUTH_TOKEN_EXPIRED";
    static final String NOT_YET_VALID = "AUTH_TOKEN_NOT_YET_VALID";
    static final String INVALID = "AUTH_TOKEN_INVALID";
    static final String IAT_ABSENT_MARKER = "mediconnect_iat_absent";

    private final JwtProperties properties;
    private final Clock clock;

    JwtClaimsValidator(JwtProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Instant exp = jwt.getExpiresAt();
        Instant iat = jwt.getIssuedAt();
        Instant nbf = jwt.getNotBefore();
        if (exp == null || iat == null || nbf == null || jwt.getClaims().containsKey(IAT_ABSENT_MARKER)) {
            return fail(MISSING);
        }
        Object issuer = jwt.getClaims().get("iss");
        if (issuer == null || !properties.issuer().equals(issuer.toString())
                || jwt.getAudience() == null || !jwt.getAudience().contains(properties.audience())) {
            return fail(INVALID);
        }
        Instant now = clock.instant();
        var skew = properties.clockSkew();
        if (!now.minus(skew).isBefore(exp)) {
            return fail(EXPIRED);
        }
        if (nbf.minus(skew).isAfter(now)) {
            return fail(NOT_YET_VALID);
        }
        if (iat.minus(skew).isAfter(now)) {
            return fail(INVALID);
        }
        return claimsWellFormed(jwt) ? OAuth2TokenValidatorResult.success() : fail(MISSING);
    }

    private static boolean claimsWellFormed(Jwt jwt) {
        Object sub = jwt.getClaims().get("sub");
        Object clinic = jwt.getClaims().get("clinic_id");
        Object role = jwt.getClaims().get("role");
        Object scope = jwt.getClaims().get("scope");
        if (!(sub instanceof String subject) || subject.isBlank() || subject.length() > 100
                || !(clinic instanceof String clinicId) || !isUuid(clinicId)
                || !(role instanceof String roleName) || !(scope instanceof String scopes) || scopes.isBlank()) {
            return false;
        }
        Role parsed = parseRole(roleName);
        if (parsed == null) {
            return false;
        }
        return (parsed != Role.PATIENT && parsed != Role.CLINICIAN) || isUuid(subject);
    }

    static Role parseRole(String value) {
        for (Role role : Role.values()) {
            if (role.name().equals(value)) {
                return role;
            }
        }
        return null;
    }

    private static boolean isUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static OAuth2TokenValidatorResult fail(String code) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(code));
    }
}
