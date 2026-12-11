package com.mediconnect.recovery;

import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.audit.AuditSink;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Implementation of {@link NoShowDetectionService}.
 *
 * <p><b>Transaction boundaries.</b> This class is deliberately not {@code @Transactional}. Every unit of work runs in
 * its own {@code REQUIRES_NEW} transaction through a {@link TransactionTemplate}: lease acquisition, each batch, and
 * lease release. A batch therefore commits or rolls back independently of earlier batches. Using a template (not
 * annotations) avoids self-invocation proxy pitfalls, so {@code processNoShowBatch} behaves identically whether it is
 * called directly or from {@code detectNoShows}.
 *
 * <p><b>Durability and restart.</b> The cursor {@code (lastEndTime, lastAppointmentId)} lives in
 * {@code scan_checkpoint} and is advanced inside the batch transaction, so it can never move without the batch effects
 * (and vice versa). A new run reads the cursor from the database, never from memory.
 *
 * <p><b>Concurrency.</b> A lease (owner + run id + expiry) allows one active scan per clinic. Every checkpoint write
 * is fenced by owner and run id; a worker that lost its lease fails its batch and rolls it back. Rows are selected with
 * {@code FOR UPDATE SKIP LOCKED} and re-verified under the lock.
 *
 * <p><b>Duplicate prevention.</b> A row leaves the eligible set (status SCHEDULED) in the same transaction that
 * creates its recovery record, outbox events and alert; database uniqueness on recovery_record.appointment_id,
 * outbox_event.idempotency_key and care_gap_alert (trigger, type) backs this up.
 *
 * <p><b>Logging.</b> Only counts and the opaque scan run id are logged; never patient or appointment identifiers and
 * never exception messages (which could embed data).
 */
@Service
public class NoShowDetectionServiceImpl implements NoShowDetectionService {

    static final String SCAN_NAME = "NO_SHOW_DETECTION";
    private static final Set<String> AUTHORIZED_ROLES = Set.of("ADMIN", "SCHEDULER", "SYSTEM");
    private static final Logger log = LoggerFactory.getLogger(NoShowDetectionServiceImpl.class);

    private final AppointmentRepository appointments;
    private final RecoveryRecordRepository recoveryRecords;
    private final CareGapAlertRepository careGapAlerts;
    private final ScanCheckpointRepository checkpoints;
    private final OutboxEventRepository outbox;
    private final AuditSink auditSink;
    private final Clock clock;
    private final NoShowScanProperties properties;
    private final TransactionTemplate requiresNew;

    public NoShowDetectionServiceImpl(AppointmentRepository appointments, RecoveryRecordRepository recoveryRecords,
            CareGapAlertRepository careGapAlerts, ScanCheckpointRepository checkpoints, OutboxEventRepository outbox,
            AuditSink auditSink, Clock clock, NoShowScanProperties properties,
            PlatformTransactionManager transactionManager) {
        this.appointments = appointments;
        this.recoveryRecords = recoveryRecords;
        this.careGapAlerts = careGapAlerts;
        this.checkpoints = checkpoints;
        this.outbox = outbox;
        this.auditSink = auditSink;
        this.clock = clock;
        this.properties = properties;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public ScanSummary detectNoShows(ScanContext context, Integer batchSize, Integer maxBatches) {
        authorize(context);
        int size = resolveBatchSize(batchSize);
        int batchLimit = resolveMaxBatches(maxBatches);

        UUID runId = UUID.randomUUID();
        ScanLease lease = new ScanLease("scan-" + runId, runId);
        ensureCheckpointExists(context.clinicId(), runId);
        acquireLease(context, lease);

        Totals totals = new Totals();
        int consecutiveFailures = 0;
        boolean hasMore = true;
        while (hasMore && totals.batches < batchLimit) {
            try {
                BatchResult result = processNoShowBatch(context, lease, size);
                consecutiveFailures = 0;
                totals.add(result);
                hasMore = result.hasMore();
            } catch (ScanLeaseLostException lost) {
                log.warn("No-show scan lost its lease scanRunId={}", runId);
                throw lost;
            } catch (RuntimeException failure) {
                // The failed batch rolled back completely, so retrying it is safe and idempotent.
                consecutiveFailures++;
                log.warn("No-show batch failed scanRunId={} consecutiveFailures={} errorType={}", runId,
                        consecutiveFailures, failure.getClass().getSimpleName());
                if (consecutiveFailures >= properties.maxConsecutiveBatchFailures()) {
                    releaseAfterFailure(context, lease);
                    throw new NoShowScanFailedException(totals.summary(runId, ScanOutcome.FAILED, true), failure);
                }
            }
        }

        ScanOutcome outcome = hasMore ? ScanOutcome.PARTIAL : ScanOutcome.COMPLETED;
        release(context, lease, outcome);
        ScanSummary summary = totals.summary(runId, outcome, hasMore);
        log.info("No-show scan finished scanRunId={} outcome={} batches={} scanned={} marked={} skipped={} alerts={}",
                runId, outcome, summary.batches(), summary.scanned(), summary.marked(), summary.skipped(),
                summary.chronicAlerts());
        return summary;
    }

    @Override
    public BatchResult processNoShowBatch(ScanContext context, ScanLease lease, int batchSize) {
        authorize(context);
        if (batchSize < 1 || batchSize > properties.maxBatchSize()) {
            throw new InvalidScanRequestException("Batch size out of range");
        }
        return requiresNew.execute(status -> runBatch(context, lease, batchSize));
    }

    private BatchResult runBatch(ScanContext context, ScanLease lease, int batchSize) {
        UUID clinicId = context.clinicId();
        Instant now = clock.instant();
        Instant cutoff = now.minus(properties.gracePeriod());

        ScanCheckpoint checkpoint = checkpoints.findByClinicIdAndScanName(clinicId, SCAN_NAME)
                .orElseThrow(ScanLeaseLostException::new);
        if (!holdsLease(checkpoint, lease, now)) {
            throw new ScanLeaseLostException();
        }

        if (checkpoint.getLastEndTime() != null) {
            List<Appointment> behind = appointments.findEligibleNoShowBatchBehindCursor(clinicId, cutoff,
                    checkpoint.getLastEndTime(), Limit.of(batchSize));
            if (!behind.isEmpty()) {
                return runCatchUpBatch(context, lease, checkpoint, behind, cutoff, now);
            }
        }

        List<Appointment> rows = checkpoint.getLastEndTime() == null
                ? appointments.findEligibleNoShowBatch(clinicId, cutoff, Limit.of(batchSize))
                : appointments.findEligibleNoShowBatchAfter(clinicId, cutoff, checkpoint.getLastEndTime(),
                        checkpoint.getLastAppointmentId(), Limit.of(batchSize));
        if (rows.isEmpty()) {
            return new BatchResult(0, 0, 0, 0, checkpoint.getLastEndTime(), checkpoint.getLastAppointmentId(), false);
        }

        int marked = 0;
        int skipped = 0;
        int alerts = 0;
        for (Appointment appointment : rows) {
            // Re-verified under the row lock: the row may have changed since the earlier read.
            if (!isEligible(appointment, cutoff)) {
                skipped++;
                continue;
            }
            marked++;
            if (markNoShow(context, appointment, now)) {
                alerts++;
            }
        }

        Appointment last = rows.get(rows.size() - 1);
        Instant lastEndTime = last.getScheduledEndTime();
        UUID lastId = last.getId();
        int advanced = checkpoints.advanceCursor(clinicId, SCAN_NAME, lease.owner(), lease.runId(), lastEndTime,
                lastId, rows.size(), 0, now.plus(properties.leaseDuration()));
        if (advanced == 0) {
            throw new ScanLeaseLostException();
        }
        return new BatchResult(rows.size(), marked, skipped, alerts, lastEndTime, lastId, rows.size() == batchSize);
    }

    /**
     * Catch-up (SPEC.md 9.2): eligible rows behind the cursor, e.g. skipped while locked by another worker. The cursor
     * does not move; only the lease and counters are renewed. Every returned row is markable, so the set shrinks and
     * the pass terminates. {@code hasMore} stays true so the run asks again before moving forward.
     */
    private BatchResult runCatchUpBatch(ScanContext context, ScanLease lease, ScanCheckpoint checkpoint,
            List<Appointment> rows, Instant cutoff, Instant now) {
        int marked = 0;
        int skipped = 0;
        int alerts = 0;
        for (Appointment appointment : rows) {
            if (!isEligible(appointment, cutoff)) {
                skipped++;
                continue;
            }
            marked++;
            if (markNoShow(context, appointment, now)) {
                alerts++;
            }
        }
        int advanced = checkpoints.advanceCursor(context.clinicId(), SCAN_NAME, lease.owner(), lease.runId(),
                checkpoint.getLastEndTime(), checkpoint.getLastAppointmentId(), rows.size(), 0,
                now.plus(properties.leaseDuration()));
        if (advanced == 0) {
            throw new ScanLeaseLostException();
        }
        return new BatchResult(rows.size(), marked, skipped, alerts, checkpoint.getLastEndTime(),
                checkpoint.getLastAppointmentId(), true);
    }

    /**
     * No-show definition (SPEC.md 4.1). A row that still shows SCHEDULED but carries a cancellation or attendance
     * marker is contradictory data. It is never marked: the cancellation cut-off (open question 1) is not decided, so
     * the service does not judge whether such a cancellation was valid, and a recorded attendance always wins.
     */
    private boolean isEligible(Appointment appointment, Instant cutoff) {
        return appointment.getStatus() == AppointmentStatus.SCHEDULED
                && !appointment.getScheduledEndTime().isAfter(cutoff)
                && appointment.getAttendedAt() == null
                && appointment.getCancelledAt() == null;
    }

    private boolean holdsLease(ScanCheckpoint checkpoint, ScanLease lease, Instant now) {
        return lease.owner().equals(checkpoint.getLeaseOwner())
                && lease.runId().equals(checkpoint.getScanRunId())
                && checkpoint.getLeaseExpiresAt() != null
                && !checkpoint.getLeaseExpiresAt().isBefore(now);
    }

    /** Marks one appointment and writes all dependent rows; returns true if a care-gap alert was raised. */
    private boolean markNoShow(ScanContext context, Appointment appointment, Instant now) {
        UUID clinicId = appointment.getClinicId();
        UUID appointmentId = appointment.getId();

        appointment.setStatus(AppointmentStatus.NO_SHOW);
        appointment.setNoShowTimestamp(now);
        appointment.setRecoveryStatus(RecoveryStatus.PENDING);

        if (recoveryRecords.findByAppointmentIdAndClinicId(appointmentId, clinicId).isEmpty()) {
            recoveryRecords.save(new RecoveryRecord(appointmentId, clinicId, appointment.getPatientId(), now,
                    now.plus(properties.recoveryWindow())));
        }
        audit(context, AuditAction.NO_SHOW_MARKED, "APPOINTMENT", appointmentId, AuditOutcome.SUCCESS);

        Map<String, Object> payload = payload(appointment, now);
        enqueue("NO_SHOW_DETECTED", appointmentId, "NO_SHOW_DETECTED:" + appointmentId, payload, now);
        // Intent only: channel choice and the consent check happen later, outside any scan transaction.
        enqueue("OUTREACH_REQUESTED", appointmentId, "OUTREACH_REQUESTED:" + appointmentId, payload, now);

        return raiseCareGapIfChronic(context, appointment, now);
    }

    /** Rolling window ending at the current appointment's scheduled start and including the current no-show. */
    private boolean raiseCareGapIfChronic(ScanContext context, Appointment appointment, Instant now) {
        Instant windowEnd = appointment.getScheduledStartTime();
        Instant windowStart = windowEnd.minus(properties.chronicWindow());
        List<AppointmentStatus> counted = properties.countRecoveredAsNoShow()
                ? List.of(AppointmentStatus.NO_SHOW, AppointmentStatus.RECOVERED)
                : List.of(AppointmentStatus.NO_SHOW);
        long count = appointments.countByPatientInWindow(appointment.getClinicId(), appointment.getPatientId(),
                counted, windowStart, windowEnd);
        if (count < properties.chronicThreshold()) {
            return false;
        }
        UUID appointmentId = appointment.getId();
        if (careGapAlerts.findByClinicIdAndTriggerAppointmentIdAndAlertType(appointment.getClinicId(), appointmentId,
                CareGapAlertType.CHRONIC_NO_SHOW).isPresent()) {
            return false;
        }
        careGapAlerts.save(new CareGapAlert(appointment.getClinicId(), appointment.getPatientId(), appointmentId,
                CareGapAlertType.CHRONIC_NO_SHOW, (int) count, windowStart, windowEnd));
        audit(context, AuditAction.CARE_GAP_RAISED, "APPOINTMENT", appointmentId, AuditOutcome.SUCCESS);
        Map<String, Object> payload = payload(appointment, now);
        payload.put("noShowCount", count);
        enqueue("CARE_GAP_RAISED", appointmentId, "CARE_GAP_RAISED:" + appointmentId, payload, now);
        return true;
    }

    /** Identifiers and timestamps only; no names, contact details or clinical data. */
    private Map<String, Object> payload(Appointment appointment, Instant now) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("appointmentId", appointment.getId().toString());
        payload.put("clinicId", appointment.getClinicId().toString());
        payload.put("patientId", appointment.getPatientId().toString());
        payload.put("noShowTimestamp", now.toString());
        return payload;
    }

    private void enqueue(String eventType, UUID aggregateId, String idempotencyKey, Map<String, Object> payload,
            Instant now) {
        if (!outbox.existsByIdempotencyKey(idempotencyKey)) {
            outbox.save(new OutboxEvent("Appointment", aggregateId, eventType, payload, idempotencyKey, now));
        }
    }

    private void authorize(ScanContext context) {
        if (!AUTHORIZED_ROLES.contains(context.actorRole())) {
            requiresNew.executeWithoutResult(status -> audit(context, AuditAction.SCAN_ACCESS_DENIED, "CLINIC",
                    context.clinicId(), AuditOutcome.DENIED));
            throw new ScanAccessDeniedException();
        }
    }

    private int resolveBatchSize(Integer requested) {
        int size = requested == null ? properties.batchSize() : requested;
        if (size < 1 || size > properties.maxBatchSize()) {
            throw new InvalidScanRequestException("Batch size out of range");
        }
        return size;
    }

    private int resolveMaxBatches(Integer requested) {
        int limit = requested == null ? properties.maxBatches() : requested;
        if (limit < 1 || limit > properties.maxBatches()) {
            throw new InvalidScanRequestException("Max batches out of range");
        }
        return limit;
    }

    /** Creates the per-clinic checkpoint row on first use; a concurrent creator winning the race is fine. */
    private void ensureCheckpointExists(UUID clinicId, UUID runId) {
        if (checkpointExists(clinicId)) {
            return;
        }
        try {
            requiresNew.executeWithoutResult(
                    status -> checkpoints.save(new ScanCheckpoint(clinicId, SCAN_NAME, runId)));
        } catch (RuntimeException raceOrFailure) {
            if (!checkpointExists(clinicId)) {
                throw raceOrFailure;
            }
        }
    }

    private boolean checkpointExists(UUID clinicId) {
        return Boolean.TRUE.equals(requiresNew.execute(
                status -> checkpoints.findByClinicIdAndScanName(clinicId, SCAN_NAME).isPresent()));
    }

    private void acquireLease(ScanContext context, ScanLease lease) {
        requiresNew.executeWithoutResult(status -> {
            Instant now = clock.instant();
            int acquired = checkpoints.tryAcquireLease(context.clinicId(), SCAN_NAME, lease.owner(), lease.runId(),
                    now, now.plus(properties.leaseDuration()));
            if (acquired == 0) {
                throw new ScanAlreadyRunningException();
            }
            audit(context, AuditAction.SCAN_STARTED, "SCAN_RUN", lease.runId(), AuditOutcome.SUCCESS);
        });
    }

    /** Completed runs reset the cursor so the next run re-examines rows that were locked or skipped meanwhile. */
    private void release(ScanContext context, ScanLease lease, ScanOutcome outcome) {
        boolean completed = outcome == ScanOutcome.COMPLETED;
        requiresNew.executeWithoutResult(status -> {
            int released = checkpoints.releaseLease(context.clinicId(), SCAN_NAME, lease.owner(), lease.runId(),
                    completed ? ScanStatus.COMPLETED : ScanStatus.RUNNING, completed);
            if (released == 0) {
                throw new ScanLeaseLostException();
            }
            audit(context, completed ? AuditAction.SCAN_COMPLETED : AuditAction.SCAN_PARTIAL, "SCAN_RUN",
                    lease.runId(), AuditOutcome.SUCCESS);
        });
    }

    /** Best effort: if this fails the lease simply expires; it must not mask the original batch failure. */
    private void releaseAfterFailure(ScanContext context, ScanLease lease) {
        try {
            requiresNew.executeWithoutResult(status -> {
                checkpoints.releaseLease(context.clinicId(), SCAN_NAME, lease.owner(), lease.runId(),
                        ScanStatus.FAILED, false);
                audit(context, AuditAction.SCAN_FAILED, "SCAN_RUN", lease.runId(), AuditOutcome.FAILURE);
            });
        } catch (RuntimeException ignored) {
            log.warn("Could not release lease after failure scanRunId={}", lease.runId());
        }
    }

    private void audit(ScanContext context, AuditAction action, String resourceType, UUID resourceId,
            AuditOutcome outcome) {
        auditSink.record(new AuditEvent(clock.instant(), context.actorId(), context.actorRole(), context.clinicId(),
                action, resourceType, resourceId, outcome, context.correlationId()));
    }

    private static final class Totals {
        private int batches;
        private long scanned;
        private long marked;
        private long skipped;
        private long alerts;

        void add(BatchResult result) {
            batches++;
            scanned += result.scanned();
            marked += result.marked();
            skipped += result.skipped();
            alerts += result.chronicAlerts();
        }

        ScanSummary summary(UUID runId, ScanOutcome outcome, boolean hasMore) {
            return new ScanSummary(runId, outcome, batches, scanned, marked, skipped, alerts, hasMore);
        }
    }
}
