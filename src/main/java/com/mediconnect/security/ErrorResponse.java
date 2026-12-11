package com.mediconnect.security;

import java.time.Instant;
import java.util.UUID;

/** The only error body the API ever returns: no stack trace, SQL, token, identifier of the failure or PHI. */
public record ErrorResponse(String code, String message, UUID correlationId, Instant timestamp) {
}
