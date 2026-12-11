package com.mediconnect.api;

import com.mediconnect.recovery.NoShowDetectionService;
import com.mediconnect.security.Caller;
import com.mediconnect.security.CorrelationIdFilter;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN/SCHEDULER with scope scan:run (enforced by the filter chain and again by the service). */
@RestController
class ScanController {

    private final NoShowDetectionService scans;

    ScanController(NoShowDetectionService scans) {
        this.scans = scans;
    }

    @PostMapping(path = "/scan/no-shows", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ScanResponse scan(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId,
            @Valid @RequestBody(required = false) ScanRequest request) {
        ScanRequest body = request == null ? new ScanRequest(null, null) : request;
        return ScanResponse.from(scans.detectNoShows(caller.toContext(correlationId), body.batchSize(),
                body.maxBatches()));
    }
}
