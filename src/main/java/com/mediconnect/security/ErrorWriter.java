package com.mediconnect.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/** Writes {@link ErrorResponse} bodies from servlet-level handlers that run outside Spring MVC. */
@Component
public class ErrorWriter {

    private final ObjectMapper mapper;
    private final Clock clock;

    ErrorWriter(ObjectMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    public ErrorResponse body(HttpServletRequest request, String code, String message) {
        return new ErrorResponse(code, message, CorrelationIdFilter.of(request), clock.instant());
    }

    void write(HttpServletRequest request, HttpServletResponse response, int status, String code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getOutputStream(), body(request, code, message));
    }
}
