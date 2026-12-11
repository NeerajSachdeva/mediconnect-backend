package com.mediconnect.security;

import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.MappedJwtClaimSetConverter;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Stateless bearer-token security. The decoder is pinned to RS256 with ONE configured public key: tokens declaring
 * {@code alg:none}, HS256 (key-confusion), RS384/RS512 or any other algorithm fail signature verification, as do tokens
 * signed by any other key. Route rules are default-deny; clinic scope comes only from the validated token.
 */
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
class SecurityConfiguration {

    static final String SCAN_SCOPE = "scan:run";
    static final String ANALYTICS_SCOPE = "analytics:read";
    static final String RECOVERY_SCOPE = "recovery:read";
    static final String PATIENT_READ_SCOPE = "patient:read";
    static final String PATIENT_WRITE_SCOPE = "patient:write";

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties, Clock clock) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(parsePublicKey(properties.publicKey()))
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtClaimsValidator(properties, clock)));
        decoder.setClaimSetConverter(raw -> {
            Map<String, Object> claims = new LinkedHashMap<>(MappedJwtClaimSetConverter.withDefaults(Map.of())
                    .convert(raw));
            // Spring invents iat (= exp - 1s) when absent; flag it so the validator can reject. This runs only after
            // the signature has been verified, so nothing about a forged token's claims is observable.
            if (!raw.containsKey("iat")) {
                claims.put(JwtClaimsValidator.IAT_ABSENT_MARKER, Boolean.TRUE);
            }
            return claims;
        });
        return decoder;
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, JwtDecoder decoder, ApiAuthenticationEntryPoint entryPoint,
            ApiAccessDeniedHandler deniedHandler) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.POST, "/scan/no-shows")
                        .access(requires(Set.of(Role.ADMIN, Role.SCHEDULER), SCAN_SCOPE))
                        .requestMatchers(HttpMethod.GET, "/analytics/no-shows")
                        .access(requires(Set.of(Role.ADMIN), ANALYTICS_SCOPE))
                        .requestMatchers(HttpMethod.GET, "/appointments/*/recovery")
                        .access(requires(Set.of(Role.CLINICIAN, Role.PATIENT), RECOVERY_SCOPE))
                        .requestMatchers(HttpMethod.POST, "/patients")
                        .access(requires(Set.of(Role.ADMIN), PATIENT_WRITE_SCOPE))
                        .requestMatchers(HttpMethod.PUT, "/patients/*")
                        .access(requires(Set.of(Role.ADMIN), PATIENT_WRITE_SCOPE))
                        .requestMatchers(HttpMethod.DELETE, "/patients/*")
                        .access(requires(Set.of(Role.ADMIN), PATIENT_WRITE_SCOPE))
                        .requestMatchers(HttpMethod.GET, "/patients/*")
                        .access(requires(Set.of(Role.ADMIN, Role.CLINICIAN, Role.PATIENT), PATIENT_READ_SCOPE))
                        .anyRequest().denyAll())
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler))
                .oauth2ResourceServer(oauth -> oauth
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler)
                        .jwt(jwt -> jwt.decoder(decoder)
                                .jwtAuthenticationConverter(new CallerAuthenticationConverter()::convert)));
        return http.build();
    }

    private static AuthorizationManager<RequestAuthorizationContext> requires(Set<Role> roles, String scope) {
        return (authentication, context) -> {
            var auth = authentication.get();
            boolean allowed = auth instanceof CallerAuthentication caller && caller.isAuthenticated()
                    && roles.contains(caller.caller().role()) && caller.caller().hasScope(scope);
            return new AuthorizationDecision(allowed);
        };
    }

    static RSAPublicKey parsePublicKey(String configured) {
        try {
            String base64 = configured.replace("\\n", "").replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
            var key = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
            RSAPublicKey rsa = (RSAPublicKey) key;
            if (rsa.getModulus().bitLength() < 2048) {
                throw new IllegalStateException("JWT public key must be RSA with at least 2048 bits");
            }
            return rsa;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("mediconnect.security.jwt.public-key is not a valid RSA public key");
        }
    }
}
