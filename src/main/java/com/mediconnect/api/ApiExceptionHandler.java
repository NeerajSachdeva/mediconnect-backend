package com.mediconnect.api;

import com.mediconnect.analytics.AnalyticsException;
import com.mediconnect.patients.PatientException;
import com.mediconnect.recovery.InvalidScanRequestException;
import com.mediconnect.recovery.NoShowScanException;
import com.mediconnect.recovery.NoShowScanFailedException;
import com.mediconnect.recovery.RecoveryException;
import com.mediconnect.recovery.ScanAccessDeniedException;
import com.mediconnect.recovery.ScanAlreadyRunningException;
import com.mediconnect.recovery.ScanLeaseLostException;
import com.mediconnect.security.CorrelationIdFilter;
import com.mediconnect.security.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Single place that turns failures into {@link ErrorResponse}. Messages are fixed strings: nothing from an exception,
 * request or token is echoed, so no stack trace, SQL, identifier or PHI can leak.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final Clock clock;

    ApiExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(RecoveryException.class)
    ResponseEntity<ErrorResponse> recovery(RecoveryException e, HttpServletRequest request) {
        return switch (e.getCode()) {
            case "ACCESS_DENIED", "FORBIDDEN_ROLE", "FORBIDDEN_CLINIC" -> denied(request);
            case "INVALID_REQUEST" -> reply(request, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid request");
            default -> reply(request, HttpStatus.UNPROCESSABLE_ENTITY, e.getCode(), "Request cannot be processed");
        };
    }

    @ExceptionHandler(PatientException.class)
    ResponseEntity<ErrorResponse> patient(PatientException e, HttpServletRequest request) {
        return switch (e.getCode()) {
            case "ACCESS_DENIED" -> denied(request);
            case "PATIENT_NOT_FOUND" -> reply(request, HttpStatus.NOT_FOUND, e.getCode(), "Patient not found");
            case "PATIENT_VERSION_CONFLICT" ->
                    reply(request, HttpStatus.CONFLICT, e.getCode(), "The patient changed; reload and retry");
            default -> reply(request, HttpStatus.UNPROCESSABLE_ENTITY, e.getCode(), "Request cannot be processed");
        };
    }

    @ExceptionHandler(AnalyticsException.class)
    ResponseEntity<ErrorResponse> analytics(AnalyticsException e, HttpServletRequest request) {
        if ("ACCESS_DENIED".equals(e.getCode())) {
            return denied(request);
        }
        return reply(request, HttpStatus.BAD_REQUEST, e.getCode(), switch (e.getCode()) {
            case "INVALID_LIMIT" -> "limit must be between 1 and 100";
            case "INVALID_DATE_RANGE" -> "from must be before to and the range must not exceed the maximum";
            default -> "Cursor is invalid";
        });
    }

    @ExceptionHandler(ScanAccessDeniedException.class)
    ResponseEntity<ErrorResponse> scanDenied(HttpServletRequest request) {
        return denied(request);
    }

    @ExceptionHandler(InvalidScanRequestException.class)
    ResponseEntity<ErrorResponse> invalidScan(HttpServletRequest request) {
        return reply(request, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "batchSize or maxBatches is out of range");
    }

    @ExceptionHandler(ScanAlreadyRunningException.class)
    ResponseEntity<ErrorResponse> scanRunning(HttpServletRequest request) {
        return reply(request, HttpStatus.CONFLICT, "SCAN_ALREADY_RUNNING", "A scan is already running");
    }

    @ExceptionHandler(ScanLeaseLostException.class)
    ResponseEntity<ErrorResponse> leaseLost(HttpServletRequest request) {
        return reply(request, HttpStatus.CONFLICT, "SCAN_LEASE_LOST", "The scan was taken over; retry");
    }

    @ExceptionHandler(NoShowScanFailedException.class)
    ResponseEntity<ErrorResponse> scanFailed(NoShowScanException e, HttpServletRequest request) {
        log.error("Scan failed correlationId={} cause={}", CorrelationIdFilter.of(request),
                e.getCause() == null ? "none" : e.getCause().getClass().getSimpleName());
        return reply(request, HttpStatus.INTERNAL_SERVER_ERROR, "SCAN_FAILED",
                "The scan stopped; committed batches are kept and a new call resumes");
    }

    @ExceptionHandler({ MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
            HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class })
    ResponseEntity<ErrorResponse> badRequest(HttpServletRequest request) {
        return reply(request, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request validation failed");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorResponse> method(HttpServletRequest request) {
        return reply(request, HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Method not allowed");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorResponse> mediaType(HttpServletRequest request) {
        return reply(request, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "Content type must be application/json");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorResponse> notFound(HttpServletRequest request) {
        return reply(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found");
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ErrorResponse> stale(HttpServletRequest request) {
        return reply(request, HttpStatus.CONFLICT, "STALE_STATE", "The resource changed; retry");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception e, HttpServletRequest request) {
        log.error("Unhandled error correlationId={} type={}", CorrelationIdFilter.of(request),
                e.getClass().getName());
        return reply(request, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected error");
    }

    private ResponseEntity<ErrorResponse> denied(HttpServletRequest request) {
        return reply(request, HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Access denied");
    }

    private ResponseEntity<ErrorResponse> reply(HttpServletRequest request, HttpStatus status, String code,
            String message) {
        return ResponseEntity.status(status).body(
                new ErrorResponse(code, message, CorrelationIdFilter.of(request), clock.instant()));
    }
}
