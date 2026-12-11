package com.mediconnect.recovery;

import com.mediconnect.integration.SchedulingService;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Outbox handlers that connect scan results to the recovery services. */
final class OutboxHandlers {

    private OutboxHandlers() {
    }

    @Component
    static class OutreachRequested implements OutboxEventHandler {

        private final RecoveryOutreachService outreach;

        OutreachRequested(RecoveryOutreachService outreach) {
            this.outreach = outreach;
        }

        @Override
        public String eventType() {
            return "OUTREACH_REQUESTED";
        }

        @Override
        public void handle(OutboxMessage message) {
            outreach.initiateRecoveryOutreach(context(message), message.uuid("appointmentId"));
        }

        @Override
        public void onRetriesExhausted(OutboxMessage message, String failureCode) {
            outreach.recordOutreachAbandoned(context(message), message.uuid("appointmentId"), failureCode);
        }
    }

    @Component
    static class CareGapRaised implements OutboxEventHandler {

        private final CareGapEscalationService escalation;

        CareGapRaised(CareGapEscalationService escalation) {
            this.escalation = escalation;
        }

        @Override
        public String eventType() {
            return "CARE_GAP_RAISED";
        }

        @Override
        public void handle(OutboxMessage message) {
            escalation.escalateCareGap(context(message), message.uuid("appointmentId"));
        }

        @Override
        public void onRetriesExhausted(OutboxMessage message, String failureCode) {
            escalation.markDeliveryFailed(context(message), message.uuid("appointmentId"));
        }
    }

    @Component
    static class SlotReleaseRequested implements OutboxEventHandler {

        private final SchedulingService scheduling;

        SlotReleaseRequested(SchedulingService scheduling) {
            this.scheduling = scheduling;
        }

        @Override
        public String eventType() {
            return OutboxWriter.SLOT_RELEASE;
        }

        @Override
        public void handle(OutboxMessage message) {
            scheduling.releaseSlot(message.uuid("clinicId"), message.text("slotRef"));
        }
    }

    /** The outbox event id is the correlation id, so every audit row of a delivery is traceable to its event. */
    private static ScanContext context(OutboxMessage message) {
        UUID clinicId = message.uuid("clinicId");
        return ScanContext.system(clinicId, message.id());
    }
}
