package com.mediconnect.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/**
 * 401 for every authentication failure. The body carries a stable code but never the reason text of the underlying
 * exception, which could echo token content.
 */
@Component
class ApiAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final Logger log = LoggerFactory.getLogger(ApiAuthenticationEntryPoint.class);

    private final ErrorWriter errors;

    ApiAuthenticationEntryPoint(ErrorWriter errors) {
        this.errors = errors;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        String code = codeFor(exception);
        log.info("Authentication rejected code={} correlationId={}", code, CorrelationIdFilter.of(request));
        response.setHeader("WWW-Authenticate", "Bearer");
        errors.write(request, response, HttpServletResponse.SC_UNAUTHORIZED, code, "Authentication failed");
    }

    static String codeFor(AuthenticationException exception) {
        if (exception instanceof InsufficientAuthenticationException && exception.getCause() == null) {
            return "AUTH_TOKEN_MISSING";
        }
        for (Throwable t = exception; t != null; t = t.getCause()) {
            if (t instanceof JwtValidationException validation) {
                for (OAuth2Error error : validation.getErrors()) {
                    if (error.getErrorCode().startsWith("AUTH_")) {
                        return error.getErrorCode();
                    }
                }
            }
        }
        return JwtClaimsValidator.INVALID;
    }
}
