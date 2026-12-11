package com.mediconnect.recovery;

import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.integration.CareCoordinatorService;
import com.mediconnect.integration.CareGapNotification;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * State: OPEN with no coordinator reference = pending delivery; OPEN with a reference = delivered; ACKNOWLEDGED and
 * CLOSED are coordinator/suppression outcomes; DELIVERY_FAILED = retries exhausted. Transactions: decision (TX), the
 * coordinator call (no TX), result (TX; concurrent writers are detected by the optimistic version).
 */
@Service
class CareGapEscalationServiceImpl implements CareGapEscalationService {

    private final CareGapAlertRepository alerts;
    private final CareCoordinatorService coordinator;
    private final RecoveryAuditor auditor;
    private final NoShowScanProperties scanProperties;
    private final Clock clock;
    private final TransactionTemplate tx;

    CareGapEscalationServiceImpl(CareGapAlertRepository alerts, CareCoordinatorService coordinator,
            RecoveryAuditor auditor, NoShowScanProperties scanProperties, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.alerts = alerts;
        this.coordinator = coordinator;
        this.auditor = auditor;
        this.scanProperties = scanProperties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private record Decision(CareGapEscalationResult early, CareGapNotification notification) {
    }

    @Override
    public CareGapEscalationResult escalateCareGap(ScanContext context, UUID triggerAppointmentId) {
        auditor.requireOperator(context);
        Decision decision = tx.execute(status -> decide(context, triggerAppointmentId));
        if (decision.early() != null) {
            return decision.early();
        }
        String ref = coordinator.notifyCareGap(decision.notification());
        tx.executeWithoutResult(status -> {
            CareGapAlert alert = load(context, triggerAppointmentId);
            if (alert.getCoordinatorRef() == null) {
                alert.setCoordinatorRef(ref);
                alert.setStatus(CareGapStatus.OPEN);
                alerts.save(alert);
                auditor.record(context, AuditAction.CARE_GAP_ESCALATED, "CARE_GAP_ALERT", alert.getId(),
                        AuditOutcome.SUCCESS);
            }
        });
        return CareGapEscalationResult.ESCALATED;
    }

    @Override
    public void markDeliveryFailed(ScanContext context, UUID triggerAppointmentId) {
        auditor.requireOperator(context);
        tx.executeWithoutResult(status -> {
            CareGapAlert alert = load(context, triggerAppointmentId);
            if (alert.getCoordinatorRef() == null && alert.getStatus() == CareGapStatus.OPEN) {
                alert.setStatus(CareGapStatus.DELIVERY_FAILED);
                alerts.save(alert);
                auditor.record(context, AuditAction.CARE_GAP_DELIVERY_FAILED, "CARE_GAP_ALERT", alert.getId(),
                        AuditOutcome.FAILURE);
            }
        });
    }

    private Decision decide(ScanContext context, UUID triggerAppointmentId) {
        CareGapAlert alert = load(context, triggerAppointmentId);
        if (alert.getCoordinatorRef() != null || alert.getStatus() == CareGapStatus.ACKNOWLEDGED
                || alert.getStatus() == CareGapStatus.CLOSED) {
            return new Decision(CareGapEscalationResult.ALREADY_ESCALATED, null);
        }
        if (isDuplicateOfDeliveredAlert(context, alert)) {
            alert.setStatus(CareGapStatus.CLOSED);
            alerts.save(alert);
            auditor.record(context, AuditAction.CARE_GAP_ESCALATION_SUPPRESSED, "CARE_GAP_ALERT", alert.getId(),
                    AuditOutcome.SUCCESS);
            return new Decision(CareGapEscalationResult.SUPPRESSED_DUPLICATE, null);
        }
        alert.setStatus(CareGapStatus.OPEN);
        return new Decision(null, new CareGapNotification(alert.getId(), alert.getClinicId(), alert.getPatientId(),
                alert.getNoShowCount(), alert.getWindowStart(), alert.getWindowEnd(),
                "CAREGAP:" + alert.getId()));
    }

    private boolean isDuplicateOfDeliveredAlert(ScanContext context, CareGapAlert alert) {
        List<CareGapAlert> others = alerts.findByClinicIdAndPatientIdAndStatusIn(context.clinicId(),
                alert.getPatientId(), Set.of(CareGapStatus.OPEN, CareGapStatus.ACKNOWLEDGED));
        return others.stream()
                .filter(other -> !other.getId().equals(alert.getId()))
                .filter(other -> other.getCoordinatorRef() != null || other.getStatus() == CareGapStatus.ACKNOWLEDGED)
                .anyMatch(other -> !other.getCreatedAt().isBefore(
                        alert.getCreatedAt().minus(scanProperties.chronicWindow())));
    }

    private CareGapAlert load(ScanContext context, UUID triggerAppointmentId) {
        return alerts.findByClinicIdAndTriggerAppointmentIdAndAlertType(context.clinicId(), triggerAppointmentId,
                CareGapAlertType.CHRONIC_NO_SHOW).orElseThrow(() -> new RecoveryException("CARE_GAP_NOT_FOUND"));
    }
}
