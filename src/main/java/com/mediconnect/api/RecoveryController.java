package com.mediconnect.api;

import com.mediconnect.recovery.RecoveryQueryService;
import com.mediconnect.security.Caller;
import com.mediconnect.security.CorrelationIdFilter;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/** Owner patient or assigned clinician only; the ownership check happens in the service, per resource. */
@RestController
class RecoveryController {

    private final RecoveryQueryService recovery;

    RecoveryController(RecoveryQueryService recovery) {
        this.recovery = recovery;
    }

    @GetMapping(path = "/appointments/{id}/recovery", produces = MediaType.APPLICATION_JSON_VALUE)
    RecoveryStatusResponse recovery(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId, @PathVariable("id") UUID id) {
        return RecoveryStatusResponse.from(
                recovery.getAppointmentRecoveryStatus(caller.toContext(correlationId), id));
    }
}
