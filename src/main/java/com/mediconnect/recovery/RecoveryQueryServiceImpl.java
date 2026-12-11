package com.mediconnect.recovery;

import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditOutcome;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class RecoveryQueryServiceImpl implements RecoveryQueryService {

    private final AppointmentRepository appointments;
    private final RecoveryRecordRepository records;
    private final RecoveryAuditor auditor;
    private final TransactionTemplate tx;

    RecoveryQueryServiceImpl(AppointmentRepository appointments, RecoveryRecordRepository records,
            RecoveryAuditor auditor, PlatformTransactionManager transactionManager) {
        this.appointments = appointments;
        this.records = records;
        this.auditor = auditor;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public RecoveryStatusView getAppointmentRecoveryStatus(ScanContext context, UUID appointmentId) {
        // The denial audit must commit even though the call fails, so the exception is thrown after the transaction.
        RecoveryStatusView view = tx.execute(status -> {
            Optional<Appointment> authorized = findAuthorized(context, appointmentId);
            if (authorized.isEmpty()) {
                auditor.record(context, AuditAction.API_ACCESS_DENIED, "APPOINTMENT", appointmentId,
                        AuditOutcome.DENIED);
                return null;
            }
            Appointment appointment = authorized.get();
            Optional<RecoveryRecord> record = records.findByAppointmentIdAndClinicId(appointmentId,
                    context.clinicId());
            auditor.record(context, AuditAction.RECOVERY_STATUS_READ, "APPOINTMENT", appointmentId,
                    AuditOutcome.SUCCESS);
            return new RecoveryStatusView(appointment.getId(), appointment.getStatus(),
                    appointment.getRecoveryStatus(), appointment.getNoShowTimestamp(),
                    appointment.getRecoveryOutreachTimestamp(), appointment.getRebookedAppointmentId(),
                    record.map(RecoveryRecord::getWindowEnd).orElse(null));
        });
        if (view == null) {
            throw new RecoveryException("ACCESS_DENIED");
        }
        return view;
    }

    private Optional<Appointment> findAuthorized(ScanContext context, UUID appointmentId) {
        UUID subject;
        try {
            subject = UUID.fromString(context.actorId());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return switch (context.actorRole()) {
            case "PATIENT" -> appointments.findByIdAndClinicIdAndPatientId(appointmentId, context.clinicId(),
                    subject);
            case "CLINICIAN" -> appointments.findByIdAndClinicIdAndProviderId(appointmentId, context.clinicId(),
                    subject);
            default -> Optional.empty();
        };
    }
}
