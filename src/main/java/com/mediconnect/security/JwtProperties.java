package com.mediconnect.security;

import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * JWT trust configuration. There are deliberately no defaults for issuer, audience or key: a missing value stops the
 * application from starting (fail closed).
 *
 * @param issuer exact expected {@code iss}
 * @param audience required member of {@code aud}
 * @param publicKey the single trusted RSA public key (PEM or bare base64 X.509); algorithm is fixed to RS256
 * @param clockSkew tolerated clock difference for exp/nbf/iat ([PROPOSED] 60 s, SPEC.md section 2)
 */
@Validated
@ConfigurationProperties(prefix = "mediconnect.security.jwt")
public record JwtProperties(@NotBlank String issuer, @NotBlank String audience, @NotBlank String publicKey,
        @DefaultValue("PT60S") Duration clockSkew) {

    public JwtProperties {
        if (clockSkew.isNegative() || clockSkew.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("mediconnect.security.jwt.clock-skew must be within 0..5 minutes");
        }
    }
}
