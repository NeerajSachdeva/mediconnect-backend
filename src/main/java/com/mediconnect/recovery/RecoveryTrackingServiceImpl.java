package com.mediconnect.recovery;

import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditOutcome;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Recovery state machine (one RecoveryRecord per no-show):
 * <pre>
 * PENDING --outreach sent--> OUTREACHED --booking linked--> REBOOKED --confirmed attendance &lt;= windowEnd--> ATTENDED
 * PENDING --booking linked---------------------^                \--attendance after windowEnd / window end--> EXPIRED
 * PENDING|OUTREACHED|REBOOKED --windowEnd &lt; now--> EXPIRED
 * EXPIRED --delayed attendance event proving attendance &lt;= windowEnd--> ATTENDED (audited RECOVERY_CORRECTED)
 * </pre>
 * The original appointment becomes RECOVERED only with ATTENDED. Booking alone only reaches REBOOKED. The window end
 * is inclusive for booking and attendance (an event exactly at {@code windowEnd} counts) and expiry is strictly
 * {@code windowEnd < now}. Those boundaries are proposed defaults, see SPEC.md open question 6.
 *
 * <p>Transactions: each inbound event is one {@code REQUIRES_NEW} transaction containing the ledger row, all state
 * changes and the audit events, so they commit or roll back together. Nothing here calls an external system; slot
 * release is requested through the outbox. Duplicates are caught by the ledger primary key. Concurrent events for the
 * same appointments serialize on {@code SELECT ... FOR UPDATE}. Event handlers lock the booked appointment, then the
 * recovery row, then the original appointment; expiry locks recovery, original, then tries booked without waiting (a locked
 * one defers that record to the next run). The hinted booking path takes the recovery row before the original
 * appointment, matching expiry; any residual deadlock is resolved by the database aborting one transaction.
 */
@Service
class RecoveryTrackingServiceImpl implements RecoveryTrackingService {

    private static final Set<RecoveryStatus> OPEN = EnumSet.of(RecoveryStatus.PENDING, RecoveryStatus.OUTREACHED);
    private static final Set<RecoveryStatus> EXPIRABLE =
            EnumSet.of(RecoveryStatus.PENDING, RecoveryStatus.OUTREACHED, RecoveryStatus.REBOOKED);

    private final AppointmentRepository appointments;
    private final RecoveryRecordRepository records;
    private final InboundEventRepository inbound;
    private final RecoveryAuditor auditor;
    private final OutboxWriter outbox;
    private final RecoveryProperties properties;
    private final NoShowScanProperties scanProperties;
    private final Clock clock;
    private final TransactionTemplate tx;

    RecoveryTrackingServiceImpl(AppointmentRepository appointments, RecoveryRecordRepository records,
            InboundEventRepository inbound, RecoveryAuditor auditor, OutboxWriter outbox,
            RecoveryProperties properties, NoShowScanProperties scanProperties, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.appointments = appointments;
        this.records = records;
        this.inbound = inbound;
        this.auditor = auditor;
        this.outbox = outbox;
        this.properties = properties;
        this.scanProperties = scanProperties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Result of handling inside the transaction; a non-null reject code is thrown only after the commit. */
    private record Step(EventOutcome outcome, String rejectCode) {
        static Step of(EventOutcome outcome) {
            return new Step(outcome, null);
        }

        static Step reject(String code) {
            return new Step(null, code);
        }
    }

    private interface Handler {
        Step handle(InboundEvent ledger);
    }

    @Override
    public EventOutcome processAppointmentBooking(ScanContext context, BookingEvent event) {
        require(event != null && event.eventId() != null && event.clinicId() != null && event.patientId() != null
                && event.bookedAppointmentId() != null && event.occurredAt() != null);
        auditor.requireSystemFor(context, event.clinicId());
        return execute(context, new InboundEvent(event.eventId(), InboundEventType.BOOKING, event.clinicId(),
                event.patientId(), event.bookedAppointmentId(), event.originalAppointmentId(), event.occurredAt(),
                true, clock.instant()), ledger -> handleBooking(context, ledger));
    }

    @Override
    public EventOutcome processAppointmentAttendance(ScanContext context, AttendanceEvent event) {
        require(event != null && event.eventId() != null && event.clinicId() != null && event.patientId() != null
                && event.appointmentId() != null && event.attendedAt() != null);
        auditor.requireSystemFor(context, event.clinicId());
        return execute(context, new InboundEvent(event.eventId(), InboundEventType.ATTENDANCE, event.clinicId(),
                event.patientId(), event.appointmentId(), null, event.attendedAt(), event.confirmed(),
                clock.instant()), ledger -> handleAttendance(context, ledger));
    }

    @Override
    public int retryParkedEvents(ScanContext context, int batchSize) {
        auditor.requireOperator(context);
        require(batchSize >= 1 && batchSize <= scanProperties.maxBatchSize());
        List<InboundEvent> due = tx.execute(status ->
                inbound.findDueParked(context.clinicId(), clock.instant(), Limit.of(batchSize)));
        ScanContext system = ScanContext.system(context.clinicId(), context.correlationId());
        int attempted = 0;
        for (InboundEvent parked : due) {
            attempted++;
            try {
                if (parked.getEventType() == InboundEventType.BOOKING) {
                    processAppointmentBooking(system, new BookingEvent(parked.getEventId(), parked.getClinicId(),
                            parked.getPatientId(), parked.getAppointmentId(), parked.getOriginalAppointmentId(),
                            parked.getOccurredAt()));
                } else {
                    processAppointmentAttendance(system, new AttendanceEvent(parked.getEventId(),
                            parked.getClinicId(), parked.getPatientId(), parked.getAppointmentId(),
                            parked.getOccurredAt(), parked.isConfirmed()));
                }
            } catch (RecoveryException rejected) {
                // already recorded as REJECTED; one bad event must not stop the rest
            }
        }
        return attempted;
    }

    @Override
    public ExpiryResult expireRecoveries(ScanContext context, int batchSize) {
        auditor.requireOperator(context);
        require(batchSize >= 1 && batchSize <= scanProperties.maxBatchSize());
        Instant now = clock.instant();
        Instant lastEnd = null;
        UUID lastId = null;
        int batches = 0;
        int expired = 0;
        int recovered = 0;
        while (true) {
            Instant cursorEnd = lastEnd;
            UUID cursorId = lastId;
            int[] counts = new int[3];
            Instant[] nextEnd = new Instant[1];
            UUID[] nextId = new UUID[1];
            tx.executeWithoutResult(status -> {
                List<RecoveryRecord> batch = cursorEnd == null
                        ? records.findExpiredBatch(context.clinicId(), EXPIRABLE, now, Limit.of(batchSize))
                        : records.findExpiredBatchAfter(context.clinicId(), EXPIRABLE, now, cursorEnd, cursorId,
                                Limit.of(batchSize));
                for (RecoveryRecord record : batch) {
                    switch (expireOne(context, record, now)) {
                        case RECOVERED -> counts[1]++;
                        case EXPIRED -> counts[0]++;
                        case DEFERRED -> { }
                    }
                    nextEnd[0] = record.getWindowEnd();
                    nextId[0] = record.getId();
                }
            });
            if (nextEnd[0] == null) {
                break;
            }
            batches++;
            expired += counts[0];
            recovered += counts[1];
            lastEnd = nextEnd[0];
            lastId = nextId[0];
        }
        return new ExpiryResult(batches, expired, recovered);
    }

    private enum Expiry { EXPIRED, RECOVERED, DEFERRED }

    /**
     * Lock order is recovery record, original, booked. Event handlers hold the booked appointment first, so waiting
     * for it here could deadlock; if another transaction holds it, the record is left for the next expiry run (that
     * handler evaluates the recovery itself).
     */
    private Expiry expireOne(ScanContext context, RecoveryRecord record, Instant now) {
        UUID clinicId = context.clinicId();
        Appointment original = appointments.findByIdAndClinicIdForUpdate(record.getAppointmentId(), clinicId)
                .orElseThrow(() -> new RecoveryException("APPOINTMENT_NOT_FOUND"));
        if (record.getStatus() == RecoveryStatus.REBOOKED && record.getRebookedAppointmentId() != null) {
            Optional<Appointment> booked = appointments.findByIdAndClinicIdSkipLocked(
                    record.getRebookedAppointmentId(), clinicId);
            if (booked.isEmpty()) {
                return Expiry.DEFERRED;
            }
            if (booked.get().getAttendedAt() != null
                    && booked.get().getPatientId().equals(record.getPatientId())
                    && !booked.get().getAttendedAt().isAfter(record.getWindowEnd())) {
                complete(context, record, original, now, AuditAction.RECOVERY_COMPLETED);
                return Expiry.RECOVERED;
            }
        }
        expire(context, record, original, now);
        return Expiry.EXPIRED;
    }

    private EventOutcome execute(ScanContext context, InboundEvent fresh, Handler handler) {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Step step = tx.execute(status -> {
                    Optional<InboundEvent> existing = inbound.findByEventIdAndClinicIdForUpdate(fresh.getEventId(),
                            fresh.getClinicId());
                    if (existing.isPresent() && existing.get().getStatus() != InboundEventStatus.PARKED) {
                        return Step.of(EventOutcome.DUPLICATE);
                    }
                    InboundEvent ledger = existing.orElse(fresh);
                    Step result = handler.handle(ledger);
                    finalizeLedger(context, ledger, result);
                    inbound.save(ledger);
                    return result.outcome() == EventOutcome.PARKED && ledger.getStatus() == InboundEventStatus.ABANDONED
                            ? Step.of(EventOutcome.ABANDONED) : result;
                });
                if (step.rejectCode() != null) {
                    throw new RecoveryException(step.rejectCode());
                }
                return step.outcome();
            } catch (DataIntegrityViolationException raced) {
                // A concurrent delivery inserted the same event id first; the retry sees it as a duplicate.
                // If it is still not visible for this clinic, the id belongs to another clinic.
                if (attempt == 1) {
                    throw new RecoveryException("EVENT_ID_CONFLICT");
                }
            }
        }
        throw new RecoveryException("EVENT_ID_CONFLICT");
    }

    private void finalizeLedger(ScanContext context, InboundEvent ledger, Step result) {
        if (result.rejectCode() != null) {
            ledger.setStatus(InboundEventStatus.REJECTED);
            ledger.setNextAttemptAt(null);
            AuditAction action = ledger.getEventType() == InboundEventType.BOOKING
                    ? AuditAction.REBOOK_REJECTED : AuditAction.ATTENDANCE_REJECTED;
            auditor.record(context, action, "INBOUND_EVENT", ledger.getEventId(), AuditOutcome.DENIED);
        } else if (result.outcome() == EventOutcome.PARKED) {
            int attempts = ledger.getAttemptCount() + 1;
            ledger.setAttemptCount(attempts);
            if (attempts >= properties.maxParkedAttempts()) {
                ledger.setStatus(InboundEventStatus.ABANDONED);
                ledger.setNextAttemptAt(null);
                auditor.record(context, AuditAction.EVENT_ABANDONED, "INBOUND_EVENT", ledger.getEventId(),
                        AuditOutcome.FAILURE);
            } else {
                ledger.setStatus(InboundEventStatus.PARKED);
                ledger.setNextAttemptAt(clock.instant().plus(properties.parkedRetryDelay().multipliedBy(attempts)));
            }
        } else {
            ledger.setStatus(InboundEventStatus.PROCESSED);
            ledger.setNextAttemptAt(null);
        }
    }

    private Step handleBooking(ScanContext context, InboundEvent event) {
        UUID clinicId = event.getClinicId();
        UUID bookedId = event.getAppointmentId();
        Optional<Appointment> bookedOpt = appointments.findByIdAndClinicIdForUpdate(bookedId, clinicId);
        if (bookedOpt.isEmpty()) {
            return Step.of(EventOutcome.PARKED);
        }
        Appointment booked = bookedOpt.get();
        if (!booked.getPatientId().equals(event.getPatientId())) {
            return Step.reject("REBOOK_PATIENT_MISMATCH");
        }
        if (booked.getStatus() != AppointmentStatus.SCHEDULED && booked.getStatus() != AppointmentStatus.ATTENDED) {
            return Step.reject("BOOKED_APPOINTMENT_NOT_ACTIVE");
        }
        if (appointments.existsByRebookedAppointmentIdAndClinicId(bookedId, clinicId)) {
            return Step.of(EventOutcome.ALREADY_LINKED);
        }

        UUID hint = event.getOriginalAppointmentId();
        RecoveryRecord record;
        if (hint != null) {
            if (hint.equals(bookedId)) {
                return Step.reject("BOOKED_IS_ORIGINAL");
            }
            // Lock order: recovery record before the original appointment (the order expiry uses).
            Optional<RecoveryRecord> found = records.findByAppointmentIdAndClinicIdForUpdate(hint, clinicId);
            Optional<Appointment> hinted = found.isEmpty()
                    ? appointments.findByIdAndClinicId(hint, clinicId)
                    : appointments.findByIdAndClinicIdForUpdate(hint, clinicId);
            if (hinted.isEmpty()) {
                return Step.of(EventOutcome.PARKED);
            }
            if (!hinted.get().getPatientId().equals(event.getPatientId())) {
                return Step.reject("REBOOK_PATIENT_MISMATCH");
            }
            if (hinted.get().getStatus() == AppointmentStatus.SCHEDULED) {
                return Step.of(EventOutcome.PARKED);
            }
            if (found.isEmpty()) {
                return Step.reject("NO_OPEN_RECOVERY");
            }
            record = found.get();
            if (record.getStatus() == RecoveryStatus.EXPIRED) {
                return Step.reject("RECOVERY_WINDOW_CLOSED");
            }
            if (!OPEN.contains(record.getStatus()) || record.getRebookedAppointmentId() != null) {
                return Step.reject("RECOVERY_NOT_OPEN");
            }
        } else {
            List<RecoveryRecord> open = records.findOpenByPatientForUpdate(clinicId, event.getPatientId(), OPEN,
                    event.getOccurredAt());
            Optional<RecoveryRecord> first = open.stream()
                    .filter(r -> r.getRebookedAppointmentId() == null && !r.getAppointmentId().equals(bookedId))
                    .findFirst();
            if (first.isEmpty()) {
                return Step.of(EventOutcome.IGNORED);
            }
            record = first.get();
        }

        Appointment original = appointments.findByIdAndClinicIdForUpdate(record.getAppointmentId(), clinicId)
                .orElseThrow(() -> new RecoveryException("APPOINTMENT_NOT_FOUND"));
        if (!original.getPatientId().equals(event.getPatientId())) {
            return Step.reject("REBOOK_PATIENT_MISMATCH");
        }
        if (event.getOccurredAt().isBefore(original.getScheduledEndTime())) {
            return hint != null ? Step.reject("BOOKING_PREDATES_NO_SHOW") : Step.of(EventOutcome.IGNORED);
        }
        if (event.getOccurredAt().isAfter(record.getWindowEnd())) {
            return Step.reject("RECOVERY_WINDOW_CLOSED");
        }

        record.setRebookedAppointmentId(bookedId);
        record.setStatus(RecoveryStatus.REBOOKED);
        records.save(record);
        original.setRebookedAppointmentId(bookedId);
        original.setRecoveryStatus(RecoveryStatus.REBOOKED);
        appointments.save(original);
        auditor.record(context, AuditAction.REBOOK_LINKED, "RECOVERY_RECORD", record.getId(), AuditOutcome.SUCCESS);

        if (booked.getAttendedAt() != null) {
            return Step.of(evaluateAttendance(context, record, original, booked.getAttendedAt()));
        }
        return Step.of(EventOutcome.LINKED);
    }

    private Step handleAttendance(ScanContext context, InboundEvent event) {
        UUID clinicId = event.getClinicId();
        Instant attendedAt = event.getOccurredAt();
        if (attendedAt.isAfter(clock.instant().plus(properties.clockSkew()))) {
            return Step.reject("ATTENDANCE_IN_FUTURE");
        }
        if (!event.isConfirmed()) {
            return Step.of(EventOutcome.IGNORED);
        }
        Optional<Appointment> found = appointments.findByIdAndClinicIdForUpdate(event.getAppointmentId(), clinicId);
        if (found.isEmpty()) {
            return Step.of(EventOutcome.PARKED);
        }
        Appointment appointment = found.get();
        if (!appointment.getPatientId().equals(event.getPatientId())) {
            return Step.reject("ATTENDANCE_PATIENT_MISMATCH");
        }
        switch (appointment.getStatus()) {
            case CANCELLED -> {
                return Step.reject("ATTENDANCE_ON_CANCELLED");
            }
            case NO_SHOW, RECOVERED -> {
                auditor.record(context, AuditAction.LATE_ATTENDANCE_NOT_APPLIED, "APPOINTMENT", appointment.getId(),
                        AuditOutcome.SUCCESS);
                return Step.of(EventOutcome.IGNORED);
            }
            case SCHEDULED -> {
                appointment.setStatus(AppointmentStatus.ATTENDED);
                appointment.setAttendedAt(attendedAt);
                appointments.save(appointment);
            }
            default -> {
                if (appointment.getAttendedAt() == null || attendedAt.isBefore(appointment.getAttendedAt())) {
                    appointment.setAttendedAt(attendedAt);
                    appointments.save(appointment);
                }
            }
        }
        auditor.record(context, AuditAction.ATTENDANCE_RECORDED, "APPOINTMENT", appointment.getId(),
                AuditOutcome.SUCCESS);

        Optional<RecoveryRecord> linked = records.findByRebookedAppointmentIdAndClinicIdForUpdate(
                appointment.getId(), clinicId);
        if (linked.isEmpty()) {
            return Step.of(EventOutcome.ATTENDANCE_RECORDED);
        }
        RecoveryRecord record = linked.get();
        Appointment original = appointments.findByIdAndClinicIdForUpdate(record.getAppointmentId(), clinicId)
                .orElseThrow(() -> new RecoveryException("APPOINTMENT_NOT_FOUND"));
        if (!record.getPatientId().equals(appointment.getPatientId())) {
            return Step.reject("ATTENDANCE_PATIENT_MISMATCH");
        }
        return Step.of(evaluateAttendance(context, record, original, appointment.getAttendedAt()));
    }

    /** Success requires attendance on or before the window end; a late or missing attendance never recovers. */
    private EventOutcome evaluateAttendance(ScanContext context, RecoveryRecord record, Appointment original,
            Instant attendedAt) {
        Instant now = clock.instant();
        boolean inWindow = !attendedAt.isAfter(record.getWindowEnd());
        if (record.getStatus() == RecoveryStatus.REBOOKED) {
            if (inWindow) {
                complete(context, record, original, now, AuditAction.RECOVERY_COMPLETED);
                return EventOutcome.RECOVERED;
            }
            expire(context, record, original, now);
            return EventOutcome.RECOVERY_EXPIRED_LATE;
        }
        if (record.getStatus() == RecoveryStatus.EXPIRED && inWindow) {
            complete(context, record, original, now, AuditAction.RECOVERY_CORRECTED);
            return EventOutcome.RECOVERED;
        }
        return EventOutcome.ATTENDANCE_RECORDED;
    }

    private void complete(ScanContext context, RecoveryRecord record, Appointment original, Instant now,
            AuditAction action) {
        record.setStatus(RecoveryStatus.ATTENDED);
        record.setOutcomeAt(now);
        records.save(record);
        original.setStatus(AppointmentStatus.RECOVERED);
        original.setRecoveryStatus(RecoveryStatus.ATTENDED);
        appointments.save(original);
        auditor.record(context, action, "RECOVERY_RECORD", record.getId(), AuditOutcome.SUCCESS);
    }

    private void expire(ScanContext context, RecoveryRecord record, Appointment original, Instant now) {
        record.setStatus(RecoveryStatus.EXPIRED);
        record.setOutcomeAt(now);
        records.save(record);
        original.setRecoveryStatus(RecoveryStatus.EXPIRED);
        appointments.save(original);
        outbox.enqueueSlotReleaseIfHeld(record, now);
        auditor.record(context, AuditAction.RECOVERY_EXPIRED, "RECOVERY_RECORD", record.getId(),
                AuditOutcome.SUCCESS);
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new RecoveryException("INVALID_REQUEST");
        }
    }
}
