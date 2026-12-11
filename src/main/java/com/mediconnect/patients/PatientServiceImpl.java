package com.mediconnect.patients;

import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.audit.AuditSink;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One transaction per use case. The audit event is written in the same transaction as the change or read, through the
 * fail-closed sink, so an audit failure rolls the operation back. Denials and not-found outcomes are also audited; the
 * transaction commits and the exception is thrown afterwards, so the denial record is kept.
 */
@Service
class PatientServiceImpl implements PatientService {

    private static final String RESOURCE = "PATIENT";

    private final PatientRepository patients;
    private final AppointmentRepository appointments;
    private final AuditSink audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    PatientServiceImpl(PatientRepository patients, AppointmentRepository appointments, AuditSink audit, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.patients = patients;
        this.appointments = appointments;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private record Result(PatientView view, String error) {
        static Result ok(PatientView view) {
            return new Result(view, null);
        }

        static Result failed(String error) {
            return new Result(null, error);
        }
    }

    @Override
    public PatientView create(PatientContext ctx, PatientData data) {
        Objects.requireNonNull(data, "data");
        return unwrap(tx.execute(status -> {
            if (!isAdmin(ctx)) {
                return denied(ctx, ctx.clinicId(), "CLINIC");
            }
            Patient saved = patients.saveAndFlush(new Patient(ctx.clinicId(), data, clock.instant()));
            record(ctx, AuditAction.PATIENT_CREATED, saved.getId(), AuditOutcome.SUCCESS);
            return Result.ok(PatientView.from(saved));
        }));
    }

    @Override
    public PatientView get(PatientContext ctx, UUID patientId) {
        return unwrap(tx.execute(status -> {
            Optional<Patient> found = patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, ctx.clinicId());
            switch (ctx.actorRole()) {
                case "ADMIN" -> {
                    if (found.isEmpty()) {
                        record(ctx, AuditAction.PATIENT_READ, patientId, AuditOutcome.FAILURE);
                        return Result.failed("PATIENT_NOT_FOUND");
                    }
                }
                case "PATIENT" -> {
                    if (found.isEmpty() || !isSubject(ctx, patientId)) {
                        return denied(ctx, patientId, RESOURCE);
                    }
                }
                case "CLINICIAN" -> {
                    if (found.isEmpty() || !isTreatingProvider(ctx, patientId)) {
                        return denied(ctx, patientId, RESOURCE);
                    }
                }
                default -> {
                    return denied(ctx, patientId, RESOURCE);
                }
            }
            record(ctx, AuditAction.PATIENT_READ, patientId, AuditOutcome.SUCCESS);
            return Result.ok(PatientView.from(found.get()));
        }));
    }

    @Override
    public PatientView update(PatientContext ctx, UUID patientId, PatientData data, long expectedVersion) {
        Objects.requireNonNull(data, "data");
        return unwrap(tx.execute(status -> {
            if (!isAdmin(ctx)) {
                return denied(ctx, patientId, RESOURCE);
            }
            Optional<Patient> found = patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, ctx.clinicId());
            if (found.isEmpty()) {
                record(ctx, AuditAction.PATIENT_UPDATED, patientId, AuditOutcome.FAILURE);
                return Result.failed("PATIENT_NOT_FOUND");
            }
            Patient patient = found.get();
            if (patient.getVersion() != expectedVersion) {
                record(ctx, AuditAction.PATIENT_UPDATED, patientId, AuditOutcome.FAILURE);
                return Result.failed("PATIENT_VERSION_CONFLICT");
            }
            patient.update(data, clock.instant());
            Patient saved = patients.saveAndFlush(patient);
            record(ctx, AuditAction.PATIENT_UPDATED, patientId, AuditOutcome.SUCCESS);
            return Result.ok(PatientView.from(saved));
        }));
    }

    @Override
    public void delete(PatientContext ctx, UUID patientId) {
        unwrap(tx.execute(status -> {
            if (!isAdmin(ctx)) {
                return denied(ctx, patientId, RESOURCE);
            }
            Optional<Patient> found = patients.findByIdAndClinicIdAndDeletedAtIsNull(patientId, ctx.clinicId());
            if (found.isEmpty()) {
                record(ctx, AuditAction.PATIENT_DELETED, patientId, AuditOutcome.FAILURE);
                return Result.failed("PATIENT_NOT_FOUND");
            }
            Patient patient = found.get();
            patient.softDelete(clock.instant());
            patients.saveAndFlush(patient);
            record(ctx, AuditAction.PATIENT_DELETED, patientId, AuditOutcome.SUCCESS);
            return Result.ok(null);
        }));
    }

    private static boolean isAdmin(PatientContext ctx) {
        return "ADMIN".equals(ctx.actorRole());
    }

    private static boolean isSubject(PatientContext ctx, UUID patientId) {
        return patientId.equals(subjectOf(ctx));
    }

    private boolean isTreatingProvider(PatientContext ctx, UUID patientId) {
        UUID provider = subjectOf(ctx);
        return provider != null
                && appointments.existsByClinicIdAndPatientIdAndProviderId(ctx.clinicId(), patientId, provider);
    }

    private static UUID subjectOf(PatientContext ctx) {
        try {
            return UUID.fromString(ctx.actorId());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Result denied(PatientContext ctx, UUID resourceId, String resourceType) {
        audit.record(new AuditEvent(clock.instant(), ctx.actorId(), ctx.actorRole(), ctx.clinicId(),
                AuditAction.PATIENT_ACCESS_DENIED, resourceType, resourceId, AuditOutcome.DENIED,
                ctx.correlationId()));
        return Result.failed("ACCESS_DENIED");
    }

    private void record(PatientContext ctx, AuditAction action, UUID resourceId, AuditOutcome outcome) {
        audit.record(new AuditEvent(clock.instant(), ctx.actorId(), ctx.actorRole(), ctx.clinicId(), action,
                RESOURCE, resourceId, outcome, ctx.correlationId()));
    }

    private static PatientView unwrap(Result result) {
        if (result.error() != null) {
            throw new PatientException(result.error());
        }
        return result.view();
    }
}
