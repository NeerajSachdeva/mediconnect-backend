package com.mediconnect.security;

import com.mediconnect.api.ApiAuditor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/** 403 ACCESS_DENIED for an authenticated caller lacking the role or scope; the denial is audited. */
@Component
class ApiAccessDeniedHandler implements AccessDeniedHandler {

    private final ErrorWriter errors;
    private final ApiAuditor auditor;

    ApiAccessDeniedHandler(ErrorWriter errors, ApiAuditor auditor) {
        this.errors = errors;
        this.auditor = auditor;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof CallerAuthentication caller) {
            auditor.recordDenied(caller.caller(), "ENDPOINT", caller.caller().clinicId(),
                    CorrelationIdFilter.of(request));
        }
        errors.write(request, response, HttpServletResponse.SC_FORBIDDEN, "ACCESS_DENIED", "Access denied");
    }
}
