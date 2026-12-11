package com.mediconnect.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/** Pure unit tests of claim rules and exact time boundaries; synthetic claims, injected clock, no network. */
class JwtClaimsValidatorTest {

    static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    static final Duration SKEW = Duration.ofSeconds(60);
    static final String ISSUER = "https://idp.synthetic.test";
    static final String AUDIENCE = "mediconnect-api";

    final JwtClaimsValidator validator = new JwtClaimsValidator(
            new JwtProperties(ISSUER, AUDIENCE, "unused-by-validator", SKEW), Clock.fixed(NOW, ZoneOffset.UTC));

    Jwt jwt(Consumer<java.util.Map<String, Object>> edit) {
        Jwt.Builder b = Jwt.withTokenValue("synthetic").header("alg", "RS256").claims(c -> {
            c.put("iss", ISSUER);
            c.put("aud", List.of(AUDIENCE));
            c.put("sub", UUID.randomUUID().toString());
            c.put("exp", NOW.plusSeconds(600));
            c.put("iat", NOW.minusSeconds(5));
            c.put("nbf", NOW.minusSeconds(5));
            c.put("clinic_id", UUID.randomUUID().toString());
            c.put("role", "PATIENT");
            c.put("scope", "recovery:read");
            edit.accept(c);
        });
        return b.build();
    }

    String codeOf(Jwt token) {
        OAuth2TokenValidatorResult result = validator.validate(token);
        assertThat(result.hasErrors()).isTrue();
        return result.getErrors().iterator().next().getErrorCode();
    }

    @Test
    void validTokenPasses() {
        assertThat(validator.validate(jwt(c -> { })).hasErrors()).isFalse();
    }

    @Test
    void expiryBoundaryIsExactlyExpPlusSkew() {
        assertThat(validator.validate(jwt(c -> c.put("exp", NOW.plusSeconds(1)))).hasErrors()).isFalse();
        assertThat(codeOf(jwt(c -> { c.put("exp", NOW.minus(SKEW)); c.put("iat", NOW.minusSeconds(900));
                c.put("nbf", NOW.minusSeconds(900)); }))).isEqualTo("AUTH_TOKEN_EXPIRED");
        assertThat(validator.validate(jwt(c -> { c.put("exp", NOW.minus(SKEW).plusSeconds(1));
                c.put("iat", NOW.minusSeconds(900)); c.put("nbf", NOW.minusSeconds(900)); })).hasErrors()).isFalse();
    }

    @Test
    void notBeforeAndIssuedAtInTheFutureBeyondSkewAreRejected() {
        assertThat(codeOf(jwt(c -> c.put("nbf", NOW.plus(SKEW).plusSeconds(1))))).isEqualTo("AUTH_TOKEN_NOT_YET_VALID");
        assertThat(validator.validate(jwt(c -> c.put("nbf", NOW.plus(SKEW)))).hasErrors()).isFalse();
        assertThat(codeOf(jwt(c -> c.put("iat", NOW.plus(SKEW).plusSeconds(1))))).isEqualTo("AUTH_TOKEN_INVALID");
        assertThat(validator.validate(jwt(c -> c.put("iat", NOW.plus(SKEW)))).hasErrors()).isFalse();
    }

    @Test
    void wrongIssuerOrAudienceIsRejected() {
        assertThat(codeOf(jwt(c -> c.put("iss", "https://evil.test")))).isEqualTo("AUTH_TOKEN_INVALID");
        assertThat(codeOf(jwt(c -> c.remove("iss")))).isEqualTo("AUTH_TOKEN_INVALID");
        assertThat(codeOf(jwt(c -> c.put("aud", List.of("other-api"))))).isEqualTo("AUTH_TOKEN_INVALID");
    }

    @Test
    void everyRequiredApplicationClaimIsMandatory() {
        for (String claim : List.of("clinic_id", "role", "scope", "sub")) {
            assertThat(codeOf(jwt(c -> c.remove(claim)))).as("missing " + claim).isEqualTo("AUTH_CLAIMS_MISSING");
        }
        assertThat(codeOf(jwt(c -> c.put("clinic_id", "not-a-uuid")))).isEqualTo("AUTH_CLAIMS_MISSING");
        assertThat(codeOf(jwt(c -> c.put("role", "SUPERUSER")))).isEqualTo("AUTH_CLAIMS_MISSING");
        assertThat(codeOf(jwt(c -> c.put("role", "admin")))).isEqualTo("AUTH_CLAIMS_MISSING");
        assertThat(codeOf(jwt(c -> c.put("scope", "  ")))).isEqualTo("AUTH_CLAIMS_MISSING");
        assertThat(codeOf(jwt(c -> c.put("sub", "x".repeat(101))))).isEqualTo("AUTH_CLAIMS_MISSING");
    }

    @Test
    void patientAndClinicianSubjectsMustBeUuidsButAdminsMayUseOpaqueIds() {
        assertThat(codeOf(jwt(c -> c.put("sub", "patient-1")))).isEqualTo("AUTH_CLAIMS_MISSING");
        assertThat(codeOf(jwt(c -> { c.put("role", "CLINICIAN"); c.put("sub", "dr-1"); })))
                .isEqualTo("AUTH_CLAIMS_MISSING");
        assertThat(validator.validate(jwt(c -> { c.put("role", "ADMIN"); c.put("sub", "admin-1"); })).hasErrors())
                .isFalse();
    }

    @Test
    void clockSkewIsBounded() {
        assertThatThrownBy(() -> new JwtProperties(ISSUER, AUDIENCE, "k", Duration.ofMinutes(6)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtProperties(ISSUER, AUDIENCE, "k", Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
