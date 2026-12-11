package com.mediconnect.patients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.audit.AuditSink;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

/** Authorization matrix and audit behaviour with mocked collaborators; synthetic data only. */
class PatientServiceImplTest {

    final PatientRepository patients = mock(PatientRepository.class);
    final AppointmentRepository appointments = mock(AppointmentRepository.class);
    final List<AuditEvent> audited = new ArrayList<>();
    final AuditSink sink = audited::add;
    final Clock clock = Clock.fixed(Instant.parse("2026-03-01T12:00:00Z"), ZoneOffset.UTC);
    final PatientServiceImpl service = new PatientServiceImpl(patients, appointments, sink, clock,
            mock(PlatformTransactionManager.class));

    final UUID clinic = UUID.randomUUID();
    final UUID patientId = UUID.randomUUID();
    final PatientData data = new PatientData("Testy", "Synthetic", LocalDate.of(1990, 1, 2), "+15550000001");

    PatientContext ctx(String role, String actor) {
        return new PatientContext(clinic, actor, role, UUID.randomUUID());
    }

    /** A persisted-looking patient: the database assigns the id and version, which a plain constructor leaves null. */
    Patient existing() {
        Patient p = mock(Patient.class);
        when(p.getId()).thenReturn(patientId);
        when(p.getGivenName()).thenReturn(data.givenName());
        when(p.getFamilyName()).thenReturn(data.familyName());
        when(p.getDateOfBirth()).thenReturn(data.dateOfBirth());
        when(p.getVersion()).thenReturn(0L);
        return p;
    }

    @Test
    void nonAdminCannotCreateUpdateOrDelete() {
        for (String role : List.of("PATIENT", "CLINICIAN", "SCHEDULER")) {
            PatientContext c = ctx(role, UUID.randomUUID().toString());
            assertThatThrownBy(() -> service.create(c, data)).isInstanceOf(PatientException.class)
                    .hasMessage("ACCESS_DENIED");
            assertThatThrownBy(() -> service.update(c, patientId, data, 0)).hasMessage("ACCESS_DENIED");
            assertThatThrownBy(() -> service.delete(c, patientId)).hasMessage("ACCESS_DENIED");
        }
        verify(patients, never()).saveAndFlush(any());
        assertThat(audited).hasSize(9).allMatch(e -> e.getAction() == AuditAction.PATIENT_ACCESS_DENIED
                && e.getOutcome() == AuditOutcome.DENIED);
    }

    @Test
    void patientCanReadOnlyTheirOwnRecord() {
        Patient found = existing();
        when(patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, clinic)).thenReturn(Optional.of(found));
        assertThat(service.get(ctx("PATIENT", patientId.toString()), patientId).givenName()).isEqualTo("Testy");
        assertThatThrownBy(() -> service.get(ctx("PATIENT", UUID.randomUUID().toString()), patientId))
                .hasMessage("ACCESS_DENIED");
        assertThatThrownBy(() -> service.get(ctx("PATIENT", "not-a-uuid"), patientId)).hasMessage("ACCESS_DENIED");
        assertThat(audited).extracting(AuditEvent::getAction).containsExactly(AuditAction.PATIENT_READ,
                AuditAction.PATIENT_ACCESS_DENIED, AuditAction.PATIENT_ACCESS_DENIED);
    }

    @Test
    void clinicianNeedsATreatingRelationshipInTheClinic() {
        UUID provider = UUID.randomUUID();
        Patient found = existing();
        when(patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, clinic)).thenReturn(Optional.of(found));
        assertThatThrownBy(() -> service.get(ctx("CLINICIAN", provider.toString()), patientId))
                .hasMessage("ACCESS_DENIED");
        when(appointments.existsByClinicIdAndPatientIdAndProviderId(clinic, patientId, provider)).thenReturn(true);
        assertThat(service.get(ctx("CLINICIAN", provider.toString()), patientId).givenName()).isEqualTo("Testy");
    }

    @Test
    void deletedOrUnknownPatientIsDeniedForNonAdminsAndSchedulersAreDenied() {
        when(patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, clinic)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(ctx("SCHEDULER", UUID.randomUUID().toString()), patientId))
                .hasMessage("ACCESS_DENIED");
        assertThatThrownBy(() -> service.get(ctx("PATIENT", patientId.toString()), patientId))
                .hasMessage("ACCESS_DENIED");
    }

    @Test
    void adminGetsNotFoundForUnknownOrDeletedAndItIsAudited() {
        when(patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, clinic)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(ctx("ADMIN", "synthetic-admin"), patientId))
                .hasMessage("PATIENT_NOT_FOUND");
        assertThatThrownBy(() -> service.update(ctx("ADMIN", "synthetic-admin"), patientId, data, 0))
                .hasMessage("PATIENT_NOT_FOUND");
        assertThatThrownBy(() -> service.delete(ctx("ADMIN", "synthetic-admin"), patientId))
                .hasMessage("PATIENT_NOT_FOUND");
        assertThat(audited).hasSize(3).allMatch(e -> e.getOutcome() == AuditOutcome.FAILURE);
    }

    @Test
    void adminCreateWritesAnAuditEventInTheClinicFromTheContext() {
        Patient saved = existing();
        when(patients.saveAndFlush(any())).thenReturn(saved);
        service.create(ctx("ADMIN", "synthetic-admin"), data);
        assertThat(audited).singleElement().satisfies(e -> {
            assertThat(e.getAction()).isEqualTo(AuditAction.PATIENT_CREATED);
            assertThat(e.getClinicId()).isEqualTo(clinic);
            assertThat(e.getOutcome()).isEqualTo(AuditOutcome.SUCCESS);
        });
    }
}
