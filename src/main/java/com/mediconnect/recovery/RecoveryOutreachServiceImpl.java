package com.mediconnect.recovery;

import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.integration.ConsentPort;
import com.mediconnect.integration.ConsentStatus;
import com.mediconnect.integration.DeliveryException;
import com.mediconnect.integration.OutreachConsent;
import com.mediconnect.integration.OutreachMessage;
import com.mediconnect.integration.PrioritySlotRequest;
import com.mediconnect.integration.PushGateway;
import com.mediconnect.integration.SchedulingService;
import com.mediconnect.integration.SmsGateway;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Transaction boundaries: every database step is its own short {@code REQUIRES_NEW} transaction, and consent lookup,
 * slot reservation and message delivery run between them with no transaction open. Order:
 * <ol>
 * <li>read-only eligibility check;</li>
 * <li>consent check (outside any transaction), preferred channel only;</li>
 * <li>TX-1: lock the recovery, re-verify, get-or-create the outreach row under the stable key
 *     {@code OUTREACH:<recordId>:<channel>}, count the attempt;</li>
 * <li>priority slot reservation (outside), then TX: persist the slot reference and audit it;</li>
 * <li>consent re-check immediately before sending;</li>
 * <li>send (outside) with the stable key as provider idempotency key;</li>
 * <li>TX-2: outreach SENT; if the recovery is still PENDING move it and the appointment to OUTREACHED; audit;
 *     enqueue an informational outbox event.</li>
 * </ol>
 * A crash between send and TX-2 is harmless: the retry re-sends under the same key and the provider deduplicates.
 */
@Service
class RecoveryOutreachServiceImpl implements RecoveryOutreachService {

    private static final Logger log = LoggerFactory.getLogger(RecoveryOutreachServiceImpl.class);

    private final AppointmentRepository appointments;
    private final RecoveryRecordRepository records;
    private final RecoveryOutreachRepository outreaches;
    private final ConsentPort consents;
    private final SchedulingService scheduling;
    private final SmsGateway sms;
    private final PushGateway push;
    private final RecoveryAuditor auditor;
    private final OutboxWriter outbox;
    private final RecoveryProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    RecoveryOutreachServiceImpl(AppointmentRepository appointments, RecoveryRecordRepository records,
            RecoveryOutreachRepository outreaches, ConsentPort consents, SchedulingService scheduling,
            SmsGateway sms, PushGateway push, RecoveryAuditor auditor, OutboxWriter outbox,
            RecoveryProperties properties, Clock clock, PlatformTransactionManager transactionManager) {
        this.appointments = appointments;
        this.records = records;
        this.outreaches = outreaches;
        this.consents = consents;
        this.scheduling = scheduling;
        this.sms = sms;
        this.push = push;
        this.auditor = auditor;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private record Eligibility(OutreachResult early, UUID recordId, UUID patientId, java.time.Instant windowEnd) {
    }

    private record Prepared(UUID outreachId, String slotRef, String key) {
    }

    @Override
    public OutreachResult initiateRecoveryOutreach(ScanContext context, UUID appointmentId) {
        auditor.requireOperator(context);
        UUID clinicId = context.clinicId();

        Eligibility eligibility = tx.execute(status -> checkEligibility(clinicId, appointmentId));
        if (eligibility.early() != null) {
            return eligibility.early();
        }
        UUID recordId = eligibility.recordId();
        UUID patientId = eligibility.patientId();

        OutreachConsent consent = consents.lookup(clinicId, patientId);
        OutreachChannel channel = consent.preferredChannel();
        if (channel == null || consent.statusFor(channel) != ConsentStatus.GRANTED) {
            tx.executeWithoutResult(status -> recordSkippedNoConsent(context, recordId, patientId, channel));
            return OutreachResult.SKIPPED_NO_CONSENT;
        }

        String key = "OUTREACH:" + recordId + ":" + channel;
        Optional<Prepared> prepared = Optional.ofNullable(tx.execute(
                status -> prepare(context, appointmentId, recordId, patientId, channel, key)));
        if (prepared.isEmpty()) {
            return OutreachResult.ALREADY_SENT;
        }

        String slotRef = prepared.get().slotRef();
        if (slotRef == null) {
            slotRef = reserveSlot(context, recordId, patientId, appointmentId, eligibility.windowEnd(), key);
        }

        OutreachConsent recheck = consents.lookup(clinicId, patientId);
        if (recheck.statusFor(channel) != ConsentStatus.GRANTED) {
            tx.executeWithoutResult(status -> recordSkippedNoConsent(context, recordId, patientId, channel));
            return OutreachResult.SKIPPED_NO_CONSENT;
        }

        String providerRef;
        OutreachMessage message = new OutreachMessage(templateFor(channel), slotRef);
        try {
            providerRef = channel == OutreachChannel.SMS
                    ? sms.send(clinicId, patientId, key, message)
                    : push.send(clinicId, patientId, key, message);
        } catch (DeliveryException e) {
            recordFailure(context, clinicId, key, e);
            throw e;
        }

        tx.executeWithoutResult(status -> completeSend(context, appointmentId, recordId, key, providerRef));
        return OutreachResult.SENT;
    }

    @Override
    public void recordOutreachAbandoned(ScanContext context, UUID appointmentId, String failureCode) {
        auditor.requireOperator(context);
        tx.executeWithoutResult(status -> {
            Optional<RecoveryRecord> record = records.findByAppointmentIdAndClinicIdForUpdate(appointmentId,
                    context.clinicId());
            if (record.isEmpty()) {
                return;
            }
            for (RecoveryOutreach row : outreaches.findByRecoveryRecordIdAndClinicIdOrderByCreatedAtAscIdAsc(
                    record.get().getId(), context.clinicId())) {
                if (row.getStatus() == OutreachStatus.QUEUED) {
                    row.setStatus(OutreachStatus.FAILED);
                    row.setFailureCode(failureCode);
                    outreaches.save(row);
                }
            }
            outbox.enqueueSlotReleaseIfHeld(record.get(), clock.instant());
            auditor.record(context, AuditAction.OUTREACH_FAILED, "RECOVERY_RECORD", record.get().getId(),
                    AuditOutcome.FAILURE);
        });
        log.warn("Outreach abandoned code={}", failureCode);
    }

    private Eligibility checkEligibility(UUID clinicId, UUID appointmentId) {
        Appointment appointment = appointments.findByIdAndClinicId(appointmentId, clinicId)
                .orElseThrow(() -> new RecoveryException("APPOINTMENT_NOT_FOUND"));
        RecoveryRecord record = records.findByAppointmentIdAndClinicId(appointmentId, clinicId)
                .orElseThrow(() -> new RecoveryException("RECOVERY_NOT_FOUND"));
        if (record.getStatus() == RecoveryStatus.OUTREACHED) {
            return new Eligibility(OutreachResult.ALREADY_SENT, null, null, null);
        }
        if (appointment.getStatus() != AppointmentStatus.NO_SHOW || record.getStatus() != RecoveryStatus.PENDING
                || clock.instant().isAfter(record.getWindowEnd())) {
            return new Eligibility(OutreachResult.NOT_ELIGIBLE, null, null, null);
        }
        return new Eligibility(null, record.getId(), record.getPatientId(), record.getWindowEnd());
    }

    /** Absent consent is audited; the skipped attempt row exists only when a preferred channel is known. */
    private void recordSkippedNoConsent(ScanContext context, UUID recordId, UUID patientId, OutreachChannel channel) {
        if (channel != null) {
            String key = "OUTREACH:" + recordId + ":" + channel;
            RecoveryOutreach row = outreaches.findByClinicIdAndIdempotencyKey(context.clinicId(), key)
                    .orElseGet(() -> new RecoveryOutreach(recordId, context.clinicId(), patientId, channel,
                            templateFor(channel), key));
            if (row.getStatus() != OutreachStatus.SENT) {
                row.setStatus(OutreachStatus.SKIPPED_NO_CONSENT);
                outreaches.save(row);
            }
        }
        auditor.record(context, AuditAction.OUTREACH_SKIPPED_NO_CONSENT, "RECOVERY_RECORD", recordId,
                AuditOutcome.SUCCESS);
    }

    private Prepared prepare(ScanContext context, UUID appointmentId, UUID recordId, UUID patientId,
            OutreachChannel channel, String key) {
        RecoveryRecord record = records.findByAppointmentIdAndClinicIdForUpdate(appointmentId, context.clinicId())
                .orElseThrow(() -> new RecoveryException("RECOVERY_NOT_FOUND"));
        RecoveryOutreach row = outreaches.findByClinicIdAndIdempotencyKey(context.clinicId(), key)
                .orElseGet(() -> new RecoveryOutreach(recordId, context.clinicId(), patientId, channel,
                        templateFor(channel), key));
        if (record.getStatus() != RecoveryStatus.PENDING) {
            if (record.getStatus() == RecoveryStatus.OUTREACHED) {
                return null;
            }
            throw new RecoveryException("RECOVERY_NOT_OPEN");
        }
        if (clock.instant().isAfter(record.getWindowEnd())) {
            throw new RecoveryException("RECOVERY_WINDOW_CLOSED");
        }
        row.setStatus(OutreachStatus.QUEUED);
        row.setAttemptCount(row.getAttemptCount() + 1);
        RecoveryOutreach saved = outreaches.save(row);
        return new Prepared(saved.getId(), saved.getPrioritySlotRef(), key);
    }

    /** Reserve outside any transaction, then persist the reference so an abandoned recovery can release it. */
    private String reserveSlot(ScanContext context, UUID recordId, UUID patientId, UUID appointmentId,
            Instant windowEnd, String key) {
        Optional<String> slot;
        try {
            slot = scheduling.reservePrioritySlot(new PrioritySlotRequest(context.clinicId(), patientId,
                    appointmentId, windowEnd, "SLOT:" + recordId));
        } catch (DeliveryException e) {
            recordFailure(context, context.clinicId(), key, e);
            throw e;
        }
        if (slot.isEmpty()) {
            if (properties.sendWithoutPrioritySlot()) {
                return null;
            }
            DeliveryException unavailable = new DeliveryException("NO_PRIORITY_SLOT", true);
            recordFailure(context, context.clinicId(), key, unavailable);
            throw unavailable;
        }
        tx.executeWithoutResult(status -> {
            RecoveryOutreach row = outreaches.findByClinicIdAndIdempotencyKey(context.clinicId(), key)
                    .orElseThrow(() -> new RecoveryException("OUTREACH_NOT_FOUND"));
            row.setPrioritySlotRef(slot.get());
            outreaches.save(row);
            auditor.record(context, AuditAction.PRIORITY_SLOT_RESERVED, "RECOVERY_RECORD", recordId,
                    AuditOutcome.SUCCESS);
        });
        return slot.get();
    }

    private void recordFailure(ScanContext context, UUID clinicId, String key, DeliveryException e) {
        tx.executeWithoutResult(status -> {
            RecoveryOutreach row = outreaches.findByClinicIdAndIdempotencyKey(clinicId, key).orElse(null);
            if (row == null) {
                return;
            }
            row.setFailureCode(e.getCode());
            row.setStatus(e.isRetryable() ? OutreachStatus.QUEUED : OutreachStatus.FAILED);
            outreaches.save(row);
            auditor.record(context, AuditAction.OUTREACH_FAILED, "RECOVERY_RECORD", row.getRecoveryRecordId(),
                    AuditOutcome.FAILURE);
        });
    }

    private void completeSend(ScanContext context, UUID appointmentId, UUID recordId, String key, String providerRef) {
        Instant now = clock.instant();
        UUID clinicId = context.clinicId();
        RecoveryRecord record = records.findByAppointmentIdAndClinicIdForUpdate(appointmentId, clinicId)
                .orElseThrow(() -> new RecoveryException("RECOVERY_NOT_FOUND"));
        RecoveryOutreach row = outreaches.findByClinicIdAndIdempotencyKey(clinicId, key)
                .orElseThrow(() -> new RecoveryException("OUTREACH_NOT_FOUND"));
        row.setStatus(OutreachStatus.SENT);
        row.setProviderMessageRef(providerRef);
        row.setFailureCode(null);
        row.setSentAt(now);
        outreaches.save(row);

        if (record.getStatus() == RecoveryStatus.PENDING) {
            Appointment appointment = appointments.findByIdAndClinicIdForUpdate(appointmentId, clinicId)
                    .orElseThrow(() -> new RecoveryException("APPOINTMENT_NOT_FOUND"));
            record.setStatus(RecoveryStatus.OUTREACHED);
            records.save(record);
            if (appointment.getStatus() == AppointmentStatus.NO_SHOW) {
                appointment.setRecoveryStatus(RecoveryStatus.OUTREACHED);
                appointment.setRecoveryOutreachTimestamp(now);
                appointments.save(appointment);
            }
        }
        auditor.record(context, AuditAction.OUTREACH_SENT, "RECOVERY_RECORD", recordId, AuditOutcome.SUCCESS);
        outbox.enqueue(OutboxWriter.OUTREACH_SENT, "RecoveryRecord", recordId, OutboxWriter.OUTREACH_SENT + ":" + key,
                Map.of("clinicId", clinicId.toString(), "appointmentId", appointmentId.toString(),
                        "channel", row.getChannel().name()), now);
    }

    private String templateFor(OutreachChannel channel) {
        return channel == OutreachChannel.SMS ? properties.smsTemplateId() : properties.pushTemplateId();
    }
}
