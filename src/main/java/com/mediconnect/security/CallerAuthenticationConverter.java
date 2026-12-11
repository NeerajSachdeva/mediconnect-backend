package com.mediconnect.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Builds the {@link Caller} from a token that {@link JwtClaimsValidator} has already accepted. */
final class CallerAuthenticationConverter implements Converter<Jwt, CallerAuthentication> {

    @Override
    public CallerAuthentication convert(Jwt jwt) {
        Role role = JwtClaimsValidator.parseRole(jwt.getClaimAsString("role"));
        Set<String> scopes = new LinkedHashSet<>(Arrays.asList(jwt.getClaimAsString("scope").trim().split("\\s+")));
        Caller caller = new Caller(jwt.getSubject(), role, UUID.fromString(jwt.getClaimAsString("clinic_id")),
                Set.copyOf(scopes));
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + role.name()));
        scopes.forEach(scope -> authorities.add(new SimpleGrantedAuthority("SCOPE_" + scope)));
        return new CallerAuthentication(caller, jwt, authorities);
    }
}
