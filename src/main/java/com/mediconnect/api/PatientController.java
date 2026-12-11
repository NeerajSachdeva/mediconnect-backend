package com.mediconnect.api;

import com.mediconnect.patients.PatientService;
import com.mediconnect.security.Caller;
import com.mediconnect.security.CorrelationIdFilter;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Patient CRUD. The clinic always comes from the token; resource-level authorization (BOLA) is enforced in
 * {@link PatientService}. There is no list endpoint (it would need a bounded cursor and is not specified).
 */
@RestController
@RequestMapping("/patients")
class PatientController {

    private final PatientService patients;

    PatientController(PatientService patients) {
        this.patients = patients;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PatientResponse> create(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId,
            @Valid @RequestBody CreatePatientRequest body) {
        PatientResponse created = PatientMapper.toResponse(
                patients.create(caller.toPatientContext(correlationId), PatientMapper.toData(body)));
        return ResponseEntity.created(URI.create("/patients/" + created.id())).body(created);
    }

    @GetMapping(path = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    PatientResponse get(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId, @PathVariable("id") UUID id) {
        return PatientMapper.toResponse(patients.get(caller.toPatientContext(correlationId), id));
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    PatientResponse update(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId, @PathVariable("id") UUID id,
            @Valid @RequestBody UpdatePatientRequest body) {
        return PatientMapper.toResponse(patients.update(caller.toPatientContext(correlationId), id,
                PatientMapper.toData(body), body.version()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal Caller caller,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE) UUID correlationId, @PathVariable("id") UUID id) {
        patients.delete(caller.toPatientContext(correlationId), id);
        return ResponseEntity.noContent().build();
    }
}
