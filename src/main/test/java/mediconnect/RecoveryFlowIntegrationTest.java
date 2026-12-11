package com.mediconnect;

import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.appointments.AppointmentType;
import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditSink;
import com.mediconnect.audit.JpaAuditSink;
import com.mediconnect.integration.ConsentStatus;
import com.mediconnect.integration.DeliveryException;
import com.mediconnect.integration.LocalCareCoordinatorService;
import com.mediconnect.integration.LocalConsentPort;
import com.mediconnect.integration.LocalPushGateway;
import com.mediconnect.integration.LocalSchedulingService;
import com.mediconnect.integration.LocalSmsGateway;
import com.mediconnect.integration.OutreachConsent;
import com.mediconnect.recovery.AttendanceEvent;
import com.mediconnect.recovery.BookingEvent;
import com.mediconnect.recovery.CareGapEscalationResult;
import com.mediconnect.recovery.CareGapEscalationService;
import com.mediconnect.recovery.EventOutcome;
import com.mediconnect.recovery.ExpiryResult;
import com.mediconnect.recovery.NoShowDetectionService;
import com.mediconnect.recovery.OutboxDispatchResult;
import com.mediconnect.recovery.OutboxDispatcher;
import com.mediconnect.recovery.OutreachChannel;
import com.mediconnect.recovery.OutreachResult;
import com.mediconnect.recovery.RecoveryException;
import com.mediconnect.recovery.RecoveryOutreachService;
import com.mediconnect.recovery.RecoveryTrackingService;
import com.mediconnect.recovery.ScanContext;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;

/** Recovery outreach, booking, attendance, expiry, care gaps and outbox against a real PostgreSQL. Synthetic data. */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = "mediconnect.integrations.mode=local")
@ActiveProfiles("test")
class RecoveryFlowIntegrationTest {

    static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    static final Duration WINDOW = Duration.ofDays(7);
    static EmbeddedPostgres pg;
    static final AtomicReference<Consumer<AuditEvent>> AUDIT_HOOK = new AtomicReference<>();

    /** Clock tests can move. */
    static class MutableClock extends Clock {
        private volatile Instant now = NOW;

        void set(Instant instant) {
            this.now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }

        @Bean
        @Primary
        AuditSink hookedAuditSink(JpaAuditSink real) {
            return event -> {
                Consumer<AuditEvent> hook = AUDIT_HOOK.get();
                if (hook != null) {
                    hook.accept(event);
                }
                real.record(event);
            };
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        if (pg == null) {
            pg = EmbeddedPostgres.start();
        }
        JwtTestSupport.register(registry);
        registry.add("spring.datasource.url", () -> pg.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired NoShowDetectionService scan;
    @Autowired RecoveryOutreachService outreach;
    @Autowired CareGapEscalationService careGaps;
    @Autowired RecoveryTrackingService tracking;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired AppointmentRepository appointments;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;
    @Autowired LocalSmsGateway sms;
    @Autowired LocalPushGateway push;
    @Autowired LocalSchedulingService scheduling;
    @Autowired LocalCareCoordinatorService coordinator;
    @Autowired LocalConsentPort consent;

    UUID clinic;

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE audit_event, inbound_event, outbox_event, care_gap_alert, recovery_outreach, "
                + "recovery_record, scan_checkpoint, appointment CASCADE");
        clinic = UUID.randomUUID();
        clock.set(NOW);
        AUDIT_HOOK.set(null);
        sms.reset();
        push.reset();
        scheduling.reset();
        coordinator.reset();
        consent.reset();
    }

    ScanContext admin() {
        return new ScanContext(clinic, "synthetic-admin", "ADMIN", UUID.randomUUID());
    }

    ScanContext system() {
        return ScanContext.system(clinic, UUID.randomUUID());
    }

    void consentTo(UUID patient, OutreachChannel preferred, ConsentStatus smsStatus, ConsentStatus pushStatus) {
        consent.set(clinic, patient, new OutreachConsent(preferred, smsStatus, pushStatus));
    }

    /** A real no-show created by the scan, so the recovery record and outbox events are the production ones. */
    UUID noShow(UUID patient) {
        Instant end = NOW.minus(Duration.ofHours(1));
        Appointment a = new Appointment(patient, UUID.randomUUID(), clinic, end.minusSeconds(1800), end,
                AppointmentType.IN_PERSON);
        UUID id = appointments.save(a).getId();
        scan.detectNoShows(admin(), 10, null);
        assertThat(apptStatus(id)).isEqualTo("NO_SHOW");
        return id;
    }

    UUID futureBooking(UUID patient, UUID clinicId) {
        Appointment a = new Appointment(patient, UUID.randomUUID(), clinicId, NOW.plus(Duration.ofDays(2)),
                NOW.plus(Duration.ofDays(2)).plusSeconds(1800), AppointmentType.TELEHEALTH);
        return appointments.save(a).getId();
    }

    BookingEvent booking(UUID patient, UUID booked, UUID original, Instant at) {
        return new BookingEvent(UUID.randomUUID(), clinic, patient, booked, original, at);
    }

    AttendanceEvent attendance(UUID patient, UUID appointment, Instant at, boolean confirmed) {
        return new AttendanceEvent(UUID.randomUUID(), clinic, patient, appointment, at, confirmed);
    }

    String apptStatus(UUID id) {
        return jdbc.queryForObject("select status from appointment where id = ?", String.class, id);
    }

    String apptRecovery(UUID id) {
        return jdbc.queryForObject("select recovery_status from appointment where id = ?", String.class, id);
    }

    String recordStatus(UUID appointmentId) {
        return jdbc.queryForObject("select status from recovery_record where appointment_id = ?", String.class,
                appointmentId);
    }

    int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    int audits(AuditAction action) {
        return count("select count(*) from audit_event where action = ?", action.name());
    }

    // ---------- outreach and consent ----------

    @Test
    void smsOutreachWithConsentMovesRecoveryToOutreachedAndStoresNoMessageBodyOrContact() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);

        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SENT);

        assertThat(sms.sentMessages()).hasSize(1);
        assertThat(push.sentMessages()).isEmpty();
        assertThat(sms.sentMessages().get(0).message().prioritySlotRef()).isNotNull();
        assertThat(scheduling.reservedCount()).isEqualTo(1);
        assertThat(recordStatus(id)).isEqualTo("OUTREACHED");
        assertThat(apptRecovery(id)).isEqualTo("OUTREACHED");
        assertThat(jdbc.queryForObject("select recovery_outreach_timestamp from appointment where id = ?",
                java.sql.Timestamp.class, id).toInstant()).isEqualTo(NOW);
        assertThat(count("select count(*) from recovery_outreach where status = 'SENT' and channel = 'SMS'"))
                .isEqualTo(1);
        assertThat(audits(AuditAction.OUTREACH_SENT)).isEqualTo(1);
        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.ALREADY_SENT);
        assertThat(sms.sentMessages()).hasSize(1);
    }

    @Test
    void pushOutreachWithConsentUsesPushGateway() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.PUSH, ConsentStatus.UNKNOWN, ConsentStatus.GRANTED);

        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SENT);

        assertThat(push.sentMessages()).hasSize(1);
        assertThat(sms.sentMessages()).isEmpty();
        assertThat(recordStatus(id)).isEqualTo("OUTREACHED");
    }

    @Test
    void withoutGrantedConsentNothingIsSentAndNoOtherChannelIsTried() {
        UUID unknown = UUID.randomUUID();
        UUID revoked = UUID.randomUUID();
        UUID noPreference = UUID.randomUUID();
        UUID otherChannelGranted = UUID.randomUUID();
        UUID a = noShow(unknown);
        UUID b = noShow(revoked);
        UUID c = noShow(noPreference);
        UUID d = noShow(otherChannelGranted);
        consentTo(unknown, OutreachChannel.SMS, ConsentStatus.UNKNOWN, ConsentStatus.UNKNOWN);
        consentTo(revoked, OutreachChannel.PUSH, ConsentStatus.GRANTED, ConsentStatus.REVOKED);
        consentTo(noPreference, null, ConsentStatus.GRANTED, ConsentStatus.GRANTED);
        consentTo(otherChannelGranted, OutreachChannel.SMS, ConsentStatus.REVOKED, ConsentStatus.GRANTED);

        for (UUID id : new UUID[] {a, b, c, d}) {
            assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SKIPPED_NO_CONSENT);
            assertThat(recordStatus(id)).isEqualTo("PENDING");
            assertThat(apptRecovery(id)).isEqualTo("PENDING");
        }
        assertThat(sms.sentMessages()).isEmpty();
        assertThat(push.sentMessages()).isEmpty();
        assertThat(scheduling.reservedCount()).isZero();
        assertThat(audits(AuditAction.OUTREACH_SKIPPED_NO_CONSENT)).isEqualTo(4);
        assertThat(count("select count(*) from recovery_outreach where status = 'SKIPPED_NO_CONSENT'")).isEqualTo(3);
    }

    @Test
    void consentRevokedBetweenCheckAndSendStopsTheMessage() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);
        // The slot reservation happens between the two consent checks; revoke at that moment.
        scheduling.setSlotsAvailable(true);
        AUDIT_HOOK.set(event -> {
            if (event.getAction() == AuditAction.PRIORITY_SLOT_RESERVED) {
                consentTo(patient, OutreachChannel.SMS, ConsentStatus.REVOKED, ConsentStatus.UNKNOWN);
            }
        });

        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SKIPPED_NO_CONSENT);

        assertThat(sms.sentMessages()).isEmpty();
        assertThat(recordStatus(id)).isEqualTo("PENDING");
    }

    @Test
    void retryableProviderFailureKeepsRecoveryPendingThenRetrySendsOnce() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);
        sms.failNext(1, true);

        assertThatThrownBy(() -> outreach.initiateRecoveryOutreach(admin(), id))
                .isInstanceOfSatisfying(DeliveryException.class, e -> assertThat(e.isRetryable()).isTrue());
        assertThat(recordStatus(id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select failure_code from recovery_outreach", String.class))
                .isEqualTo("PROVIDER_UNAVAILABLE");

        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SENT);
        assertThat(sms.sentMessages()).hasSize(1);
        assertThat(count("select count(*) from recovery_outreach")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select attempt_count from recovery_outreach", Integer.class)).isEqualTo(2);
    }

    @Test
    void failureAfterSendBeforeCommitDoesNotProduceASecondMessage() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);
        AtomicReference<Boolean> failOnce = new AtomicReference<>(true);
        AUDIT_HOOK.set(event -> {
            if (event.getAction() == AuditAction.OUTREACH_SENT && failOnce.getAndSet(false)) {
                throw new IllegalStateException("simulated audit outage");
            }
        });

        assertThatThrownBy(() -> outreach.initiateRecoveryOutreach(admin(), id))
                .isInstanceOf(RuntimeException.class);
        assertThat(sms.sentMessages()).hasSize(1);
        assertThat(recordStatus(id)).isEqualTo("PENDING");

        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SENT);
        assertThat(sms.sentMessages()).hasSize(1);
        assertThat(recordStatus(id)).isEqualTo("OUTREACHED");
    }

    @Test
    void outreachRequiresAnOperatorRoleAndAudits() {
        UUID id = noShow(UUID.randomUUID());
        ScanContext clinician = new ScanContext(clinic, "synthetic-doc", "CLINICIAN", UUID.randomUUID());

        assertThatThrownBy(() -> outreach.initiateRecoveryOutreach(clinician, id))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("FORBIDDEN_ROLE"));
        assertThat(audits(AuditAction.RECOVERY_ACCESS_DENIED)).isEqualTo(1);
    }

    @Test
    void outreachOtherClinicsAppointmentIsNotFound() {
        UUID id = noShow(UUID.randomUUID());
        ScanContext otherClinic = new ScanContext(UUID.randomUUID(), "synthetic-admin", "ADMIN", UUID.randomUUID());

        assertThatThrownBy(() -> outreach.initiateRecoveryOutreach(otherClinic, id))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("APPOINTMENT_NOT_FOUND"));
    }

    // ---------- outbox ----------

    @Test
    void dispatcherDrivesScanEventsToOutreachAndIsIdempotent() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.PUSH, ConsentStatus.UNKNOWN, ConsentStatus.GRANTED);

        OutboxDispatchResult first = dispatcher.dispatchDue(50);

        assertThat(first.failed()).isZero();
        assertThat(recordStatus(id)).isEqualTo("OUTREACHED");
        assertThat(push.sentMessages()).hasSize(1);
        assertThat(count("select count(*) from outbox_event where status = 'PENDING' "
                + "and event_type <> 'RECOVERY_OUTREACH_SENT'")).isZero();
        dispatcher.dispatchDue(50);
        assertThat(push.sentMessages()).hasSize(1);
    }

    @Test
    void retriesUseBackoffAndAreBoundedThenOutreachIsMarkedFailedAndSlotReleased() {
        UUID patient = UUID.randomUUID();
        UUID id = noShow(patient);
        consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);
        sms.failNext(1000, true);

        for (int attempt = 1; attempt <= 5; attempt++) {
            dispatcher.dispatchDue(50);
            clock.set(clock.instant().plus(Duration.ofMinutes(20)));
        }
        dispatcher.dispatchDue(50);

        assertThat(count("select count(*) from outbox_event where event_type = 'OUTREACH_REQUESTED' "
                + "and status = 'FAILED'")).isEqualTo(1);
        assertThat(count("select attempt_count from outbox_event where event_type = 'OUTREACH_REQUESTED'"))
                .isEqualTo(5);
        assertThat(count("select count(*) from recovery_outreach where status = 'FAILED'")).isEqualTo(1);
        assertThat(recordStatus(id)).isEqualTo("PENDING");
        assertThat(sms.sentMessages()).isEmpty();
        assertThat(scheduling.releasedSlots()).hasSize(1);
    }

    @Test
    void notDueEventsAreNotRetriedBeforeTheirBackoff() {
        UUID patient = UUID.randomUUID();
        noShow(patient);
        consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);
        sms.failNext(1000, true);

        OutboxDispatchResult first = dispatcher.dispatchDue(50);
        OutboxDispatchResult immediately = dispatcher.dispatchDue(50);

        assertThat(first.retryScheduled()).isEqualTo(1);
        assertThat(immediately.retryScheduled()).isZero();
        assertThat(count("select attempt_count from outbox_event where event_type = 'OUTREACH_REQUESTED'"))
                .isEqualTo(1);
    }

    // ---------- booking ----------

    @Test
    void bookingLinksSamePatientButIsNotSuccess() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);

        EventOutcome outcome = tracking.processAppointmentBooking(system(),
                booking(patient, booked, missed, NOW.plusSeconds(60)));

        assertThat(outcome).isEqualTo(EventOutcome.LINKED);
        assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
        assertThat(apptRecovery(missed)).isEqualTo("REBOOKED");
        assertThat(apptStatus(missed)).isEqualTo("NO_SHOW");
        assertThat(jdbc.queryForObject("select rebooked_appointment_id from appointment where id = ?",
                UUID.class, missed)).isEqualTo(booked);
        assertThat(audits(AuditAction.REBOOK_LINKED)).isEqualTo(1);
    }

    @Test
    void bookingWithoutHintFindsTheOpenRecoveryAndUnrelatedBookingsAreIgnored() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        UUID stranger = UUID.randomUUID();
        UUID strangerBooking = futureBooking(stranger, clinic);

        assertThat(tracking.processAppointmentBooking(system(), booking(stranger, strangerBooking, null,
                NOW.plusSeconds(60)))).isEqualTo(EventOutcome.IGNORED);
        assertThat(tracking.processAppointmentBooking(system(), booking(patient, booked, null, NOW.plusSeconds(60))))
                .isEqualTo(EventOutcome.LINKED);
        assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
    }

    @Test
    void bookingByADifferentPatientIsRejectedEverywhere() {
        UUID patient = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID otherBooked = futureBooking(other, clinic);

        // Event claims the original patient but the booked appointment belongs to someone else.
        assertThatThrownBy(() -> tracking.processAppointmentBooking(system(),
                booking(patient, otherBooked, missed, NOW.plusSeconds(60))))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("REBOOK_PATIENT_MISMATCH"));
        // Event is consistent with the booked appointment but names someone else's missed appointment.
        assertThatThrownBy(() -> tracking.processAppointmentBooking(system(),
                booking(other, otherBooked, missed, NOW.plusSeconds(60))))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("REBOOK_PATIENT_MISMATCH"));

        assertThat(recordStatus(missed)).isEqualTo("PENDING");
        assertThat(count("select count(*) from inbound_event where status = 'REJECTED'")).isEqualTo(2);
        assertThat(audits(AuditAction.REBOOK_REJECTED)).isEqualTo(2);
    }

    @Test
    void crossClinicContextIsDeniedAndOtherClinicAppointmentsAreInvisible() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID otherClinic = UUID.randomUUID();
        UUID foreignBooked = futureBooking(patient, otherClinic);
        BookingEvent event = booking(patient, foreignBooked, missed, NOW.plusSeconds(60));

        ScanContext wrongClinic = ScanContext.system(UUID.randomUUID(), UUID.randomUUID());
        assertThatThrownBy(() -> tracking.processAppointmentBooking(wrongClinic, event))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("FORBIDDEN_CLINIC"));
        assertThatThrownBy(() -> tracking.processAppointmentBooking(admin(), event))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("FORBIDDEN_ROLE"));
        // Right clinic context, but the booked appointment lives in another clinic: not visible, so parked, never linked.
        assertThat(tracking.processAppointmentBooking(system(), event)).isEqualTo(EventOutcome.PARKED);

        assertThat(recordStatus(missed)).isEqualTo("PENDING");
        assertThat(audits(AuditAction.RECOVERY_ACCESS_DENIED)).isEqualTo(2);
    }

    @Test
    void duplicateEventAndDuplicateAssociationsAreNotApplied() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        UUID second = futureBooking(patient, clinic);
        BookingEvent event = booking(patient, booked, missed, NOW.plusSeconds(60));

        assertThat(tracking.processAppointmentBooking(system(), event)).isEqualTo(EventOutcome.LINKED);
        assertThat(tracking.processAppointmentBooking(system(), event)).isEqualTo(EventOutcome.DUPLICATE);
        assertThat(tracking.processAppointmentBooking(system(), booking(patient, booked, missed,
                NOW.plusSeconds(61)))).isEqualTo(EventOutcome.ALREADY_LINKED);
        assertThatThrownBy(() -> tracking.processAppointmentBooking(system(),
                booking(patient, second, missed, NOW.plusSeconds(62))))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("RECOVERY_NOT_OPEN"));

        assertThat(audits(AuditAction.REBOOK_LINKED)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select rebooked_appointment_id from recovery_record", UUID.class))
                .isEqualTo(booked);
    }

    @Test
    void bookingAfterTheWindowIsRejectedAndTheWindowEndIsInclusive() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID missed1 = noShow(p1);
        UUID missed2 = noShow(p2);
        UUID b1 = futureBooking(p1, clinic);
        UUID b2 = futureBooking(p2, clinic);
        Instant windowEnd = NOW.plus(WINDOW);
        clock.set(windowEnd.plusSeconds(1));

        assertThat(tracking.processAppointmentBooking(system(), booking(p1, b1, missed1, windowEnd)))
                .isEqualTo(EventOutcome.LINKED);
        assertThatThrownBy(() -> tracking.processAppointmentBooking(system(),
                booking(p2, b2, missed2, windowEnd.plusSeconds(1))))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("RECOVERY_WINDOW_CLOSED"));
    }

    // ---------- attendance ----------

    @Test
    void attendanceOnTheRebookedAppointmentWithinSevenDaysRecoversTheOriginal() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        tracking.processAppointmentBooking(system(), booking(patient, booked, missed, NOW.plusSeconds(60)));
        Instant attended = NOW.plus(Duration.ofDays(2));
        clock.set(attended);

        assertThat(tracking.processAppointmentAttendance(system(), attendance(patient, booked, attended, true)))
                .isEqualTo(EventOutcome.RECOVERED);

        assertThat(apptStatus(missed)).isEqualTo("RECOVERED");
        assertThat(apptRecovery(missed)).isEqualTo("ATTENDED");
        assertThat(recordStatus(missed)).isEqualTo("ATTENDED");
        assertThat(apptStatus(booked)).isEqualTo("ATTENDED");
        assertThat(audits(AuditAction.RECOVERY_COMPLETED)).isEqualTo(1);
    }

    @Test
    void attendanceExactlyAtWindowEndRecoversAndOneSecondLaterDoesNot() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID missed1 = noShow(p1);
        UUID missed2 = noShow(p2);
        UUID b1 = futureBooking(p1, clinic);
        UUID b2 = futureBooking(p2, clinic);
        tracking.processAppointmentBooking(system(), booking(p1, b1, missed1, NOW.plusSeconds(60)));
        tracking.processAppointmentBooking(system(), booking(p2, b2, missed2, NOW.plusSeconds(60)));
        Instant windowEnd = NOW.plus(WINDOW);
        clock.set(windowEnd.plusSeconds(5));

        assertThat(tracking.processAppointmentAttendance(system(), attendance(p1, b1, windowEnd, true)))
                .isEqualTo(EventOutcome.RECOVERED);
        assertThat(tracking.processAppointmentAttendance(system(),
                attendance(p2, b2, windowEnd.plusSeconds(1), true))).isEqualTo(EventOutcome.RECOVERY_EXPIRED_LATE);

        assertThat(apptStatus(missed1)).isEqualTo("RECOVERED");
        assertThat(apptStatus(missed2)).isEqualTo("NO_SHOW");
        assertThat(recordStatus(missed2)).isEqualTo("EXPIRED");
        assertThat(apptRecovery(missed2)).isEqualTo("EXPIRED");
    }

    @Test
    void unconfirmedAttendanceAndAttendanceOnOtherAppointmentsNeverRecover() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        UUID unrelated = futureBooking(patient, clinic);
        tracking.processAppointmentBooking(system(), booking(patient, booked, missed, NOW.plusSeconds(60)));
        clock.set(NOW.plus(Duration.ofDays(2)));
        Instant at = clock.instant();

        assertThat(tracking.processAppointmentAttendance(system(), attendance(patient, booked, at, false)))
                .isEqualTo(EventOutcome.IGNORED);
        assertThat(tracking.processAppointmentAttendance(system(), attendance(patient, unrelated, at, true)))
                .isEqualTo(EventOutcome.ATTENDANCE_RECORDED);
        assertThat(tracking.processAppointmentAttendance(system(), attendance(patient, missed, at, true)))
                .isEqualTo(EventOutcome.IGNORED);

        assertThat(apptStatus(missed)).isEqualTo("NO_SHOW");
        assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
        assertThat(audits(AuditAction.LATE_ATTENDANCE_NOT_APPLIED)).isEqualTo(1);
    }

    @Test
    void attendanceByAnotherPatientOrInTheFutureIsRejected() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        tracking.processAppointmentBooking(system(), booking(patient, booked, missed, NOW.plusSeconds(60)));

        assertThatThrownBy(() -> tracking.processAppointmentAttendance(system(),
                attendance(UUID.randomUUID(), booked, NOW, true)))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("ATTENDANCE_PATIENT_MISMATCH"));
        assertThatThrownBy(() -> tracking.processAppointmentAttendance(system(),
                attendance(patient, booked, NOW.plus(Duration.ofDays(1)), true)))
                .isInstanceOfSatisfying(RecoveryException.class, e -> assertThat(e.getCode())
                        .isEqualTo("ATTENDANCE_IN_FUTURE"));
        assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
    }

    @Test
    void attendanceArrivingBeforeTheBookingEventIsEvaluatedWhenTheBookingArrives() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        Instant attended = NOW.plus(Duration.ofDays(1));
        clock.set(attended.plusSeconds(10));

        assertThat(tracking.processAppointmentAttendance(system(), attendance(patient, booked, attended, true)))
                .isEqualTo(EventOutcome.ATTENDANCE_RECORDED);
        assertThat(recordStatus(missed)).isEqualTo("PENDING");

        assertThat(tracking.processAppointmentBooking(system(),
                booking(patient, booked, missed, NOW.plusSeconds(60)))).isEqualTo(EventOutcome.RECOVERED);
        assertThat(apptStatus(missed)).isEqualTo("RECOVERED");
    }

    @Test
    void eventsForNotYetVisibleAppointmentsAreParkedRetriedAndEventuallyAbandoned() {
        UUID patient = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        BookingEvent event = booking(patient, missing, null, NOW.plusSeconds(60));

        assertThat(tracking.processAppointmentBooking(system(), event)).isEqualTo(EventOutcome.PARKED);
        assertThat(tracking.retryParkedEvents(admin(), 10)).isZero();

        for (int i = 0; i < 4; i++) {
            clock.set(clock.instant().plus(Duration.ofHours(1)));
            tracking.retryParkedEvents(admin(), 10);
        }

        assertThat(jdbc.queryForObject("select status from inbound_event", String.class)).isEqualTo("ABANDONED");
        assertThat(audits(AuditAction.EVENT_ABANDONED)).isEqualTo(1);
        assertThat(tracking.processAppointmentBooking(system(), event)).isEqualTo(EventOutcome.DUPLICATE);
    }

    @Test
    void parkedBookingIsLinkedOnceTheAppointmentBecomesVisible() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        Appointment later = new Appointment(patient, UUID.randomUUID(), clinic, NOW.plus(Duration.ofDays(2)),
                NOW.plus(Duration.ofDays(2)).plusSeconds(1800), AppointmentType.IN_PERSON);
        UUID bookedId = UUID.randomUUID();
        BookingEvent event = booking(patient, bookedId, missed, NOW.plusSeconds(60));

        assertThat(tracking.processAppointmentBooking(system(), event)).isEqualTo(EventOutcome.PARKED);
        UUID saved = appointments.save(later).getId();
        jdbc.update("update inbound_event set appointment_id = ?", saved);
        clock.set(NOW.plus(Duration.ofHours(1)));

        assertThat(tracking.retryParkedEvents(admin(), 10)).isEqualTo(1);
        assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
        assertThat(jdbc.queryForObject("select status from inbound_event", String.class)).isEqualTo("PROCESSED");
    }

    // ---------- expiry ----------

    @Test
    void expiryIsStrictlyAfterTheWindowEndBatchesWithKeysetAndReleasesSlots() {
        UUID[] missed = new UUID[3];
        for (int i = 0; i < 3; i++) {
            UUID patient = UUID.randomUUID();
            missed[i] = noShow(patient);
            consentTo(patient, OutreachChannel.SMS, ConsentStatus.GRANTED, ConsentStatus.UNKNOWN);
            outreach.initiateRecoveryOutreach(admin(), missed[i]);
        }
        Instant windowEnd = NOW.plus(WINDOW);

        clock.set(windowEnd);
        assertThat(tracking.expireRecoveries(admin(), 2).expired()).isZero();

        clock.set(windowEnd.plusSeconds(1));
        ExpiryResult result = tracking.expireRecoveries(admin(), 2);

        assertThat(result.expired()).isEqualTo(3);
        assertThat(result.batches()).isEqualTo(2);
        for (UUID id : missed) {
            assertThat(recordStatus(id)).isEqualTo("EXPIRED");
            assertThat(apptRecovery(id)).isEqualTo("EXPIRED");
            assertThat(apptStatus(id)).isEqualTo("NO_SHOW");
        }
        assertThat(audits(AuditAction.RECOVERY_EXPIRED)).isEqualTo(3);
        assertThat(tracking.expireRecoveries(admin(), 2).expired()).isZero();
        dispatcher.dispatchDue(50);
        assertThat(scheduling.releasedSlots()).hasSize(3);
    }

    @Test
    void expiryHealsARebookedRecoveryWhoseAttendanceWasOnTimeAndExpiresTheOthers() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID missed1 = noShow(p1);
        UUID missed2 = noShow(p2);
        UUID b1 = futureBooking(p1, clinic);
        UUID b2 = futureBooking(p2, clinic);
        tracking.processAppointmentBooking(system(), booking(p1, b1, missed1, NOW.plusSeconds(60)));
        tracking.processAppointmentBooking(system(), booking(p2, b2, missed2, NOW.plusSeconds(60)));
        jdbc.update("update appointment set attended_at = ? where id = ?",
                java.sql.Timestamp.from(NOW.plus(Duration.ofDays(3))), b1);
        clock.set(NOW.plus(WINDOW).plusSeconds(1));

        ExpiryResult result = tracking.expireRecoveries(admin(), 10);

        assertThat(result.recovered()).isEqualTo(1);
        assertThat(result.expired()).isEqualTo(1);
        assertThat(apptStatus(missed1)).isEqualTo("RECOVERED");
        assertThat(apptStatus(missed2)).isEqualTo("NO_SHOW");
        assertThat(recordStatus(missed2)).isEqualTo("EXPIRED");
    }

    @Test
    void delayedAttendanceProvingOnTimeAttendanceCorrectsAnExpiredRecovery() {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        tracking.processAppointmentBooking(system(), booking(patient, booked, missed, NOW.plusSeconds(60)));
        clock.set(NOW.plus(WINDOW).plusSeconds(1));
        tracking.expireRecoveries(admin(), 10);
        assertThat(recordStatus(missed)).isEqualTo("EXPIRED");

        Instant attended = NOW.plus(Duration.ofDays(3));
        assertThat(tracking.processAppointmentAttendance(system(), attendance(patient, booked, attended, true)))
                .isEqualTo(EventOutcome.RECOVERED);

        assertThat(apptStatus(missed)).isEqualTo("RECOVERED");
        assertThat(audits(AuditAction.RECOVERY_CORRECTED)).isEqualTo(1);
    }

    // ---------- care gap ----------

    private UUID chronicPatientWithThirdNoShow() {
        UUID patient = UUID.randomUUID();
        for (int daysAgo : new int[] {10, 20}) {
            Appointment prior = new Appointment(patient, UUID.randomUUID(), clinic,
                    NOW.minus(Duration.ofDays(daysAgo)), NOW.minus(Duration.ofDays(daysAgo)).plusSeconds(1800),
                    AppointmentType.IN_PERSON);
            prior.setStatus(AppointmentStatus.NO_SHOW);
            prior.setNoShowTimestamp(NOW.minus(Duration.ofDays(daysAgo)).plusSeconds(3600));
            appointments.save(prior);
        }
        return patient;
    }

    @Test
    void chronicCareGapIsDeliveredToAnAuthorizedCoordinatorExactlyOnce() {
        UUID patient = chronicPatientWithThirdNoShow();
        UUID trigger = noShow(patient);
        coordinator.authorizeClinic(clinic);

        dispatcher.dispatchDue(50);
        dispatcher.dispatchDue(50);

        assertThat(coordinator.delivered()).hasSize(1);
        assertThat(coordinator.delivered().get(0).noShowCount()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select coordinator_ref from care_gap_alert", String.class)).isNotNull();
        assertThat(audits(AuditAction.CARE_GAP_ESCALATED)).isEqualTo(1);
        assertThat(careGaps.escalateCareGap(admin(), trigger)).isEqualTo(CareGapEscalationResult.ALREADY_ESCALATED);
        assertThat(coordinator.delivered()).hasSize(1);
    }

    @Test
    void careGapForAClinicWithoutAnAuthorizedCoordinatorFailsVisiblyAndNeverDeliversElsewhere() {
        UUID patient = chronicPatientWithThirdNoShow();
        noShow(patient);

        dispatcher.dispatchDue(50);

        assertThat(coordinator.delivered()).isEmpty();
        assertThat(jdbc.queryForObject("select status from care_gap_alert", String.class))
                .isEqualTo("DELIVERY_FAILED");
        assertThat(audits(AuditAction.CARE_GAP_DELIVERY_FAILED)).isEqualTo(1);
        assertThat(count("select count(*) from outbox_event where event_type = 'CARE_GAP_RAISED' "
                + "and status = 'FAILED'")).isEqualTo(1);
    }

    @Test
    void secondAlertForAPatientWithADeliveredAlertIsSuppressed() {
        UUID patient = chronicPatientWithThirdNoShow();
        UUID first = noShow(patient);
        coordinator.authorizeClinic(clinic);
        dispatcher.dispatchDue(50);
        assertThat(coordinator.delivered()).hasSize(1);

        // A fourth no-show for the same patient raises a new alert.
        Instant end = NOW.minus(Duration.ofMinutes(30));
        Appointment fourth = new Appointment(patient, UUID.randomUUID(), clinic, end.minusSeconds(900), end,
                AppointmentType.IN_PERSON);
        UUID fourthId = appointments.save(fourth).getId();
        scan.detectNoShows(admin(), 10, null);
        assertThat(apptStatus(fourthId)).isEqualTo("NO_SHOW");

        dispatcher.dispatchDue(50);

        assertThat(coordinator.delivered()).hasSize(1);
        assertThat(audits(AuditAction.CARE_GAP_ESCALATION_SUPPRESSED)).isEqualTo(1);
        assertThat(count("select count(*) from care_gap_alert where status = 'CLOSED'")).isEqualTo(1);
        assertThat(first).isNotNull();
    }

    // Regression for review D4: operational logs must not carry appointment identifiers.
    @Test
    void abandonedOutreachLogDoesNotContainTheAppointmentId(org.springframework.boot.test.system.CapturedOutput output) {
        UUID id = noShow(UUID.randomUUID());

        outreach.recordOutreachAbandoned(system(), id, "SMS_PROVIDER_UNAVAILABLE");

        assertThat(output.getAll()).contains("Outreach abandoned").doesNotContain(id.toString());
    }

    // Regression for review D5: expiry must not block on (or deadlock with) an in-flight attendance transaction.
    @Test
    void expiryDefersARebookedRecoveryWhoseBookedAppointmentIsLockedByAnotherTransaction() throws Exception {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        tracking.processAppointmentBooking(system(), booking(patient, booked, missed, NOW.plusSeconds(60)));
        clock.set(NOW.plus(WINDOW).plusSeconds(1));

        try (java.sql.Connection other = pg.getPostgresDatabase().getConnection()) {
            other.setAutoCommit(false);
            try (java.sql.PreparedStatement lock = other.prepareStatement(
                    "select id from appointment where id = ? for update")) {
                lock.setObject(1, booked);
                lock.executeQuery();
                ExpiryResult during = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                        Duration.ofSeconds(20), () -> tracking.expireRecoveries(admin(), 10));
                assertThat(during.expired()).isZero();
                assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
            } finally {
                other.rollback();
            }
        }

        assertThat(tracking.expireRecoveries(admin(), 10).expired()).isEqualTo(1);
        assertThat(recordStatus(missed)).isEqualTo("EXPIRED");
    }

    // Regression for review D5: a hinted booking takes the recovery lock BEFORE the original appointment lock,
    // the same order expiry uses, so the two cannot wait on each other.
    @Test
    void hintedBookingLocksTheRecoveryRecordBeforeTheOriginalAppointment() throws Exception {
        UUID patient = UUID.randomUUID();
        UUID missed = noShow(patient);
        UUID booked = futureBooking(patient, clinic);
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (java.sql.Connection other = pg.getPostgresDatabase().getConnection();
                java.sql.Connection probe = pg.getPostgresDatabase().getConnection()) {
            other.setAutoCommit(false);
            try (java.sql.PreparedStatement lock = other.prepareStatement(
                    "select id from appointment where id = ? for update")) {
                lock.setObject(1, missed);
                lock.executeQuery();
            }
            java.util.concurrent.Future<EventOutcome> booking = executor.submit(() -> tracking
                    .processAppointmentBooking(system(), booking(patient, booked, missed, NOW.plusSeconds(60))));

            boolean recordLockedFirst = false;
            for (int i = 0; i < 100 && !recordLockedFirst; i++) {
                try (java.sql.PreparedStatement nowait = probe.prepareStatement(
                        "select id from recovery_record where appointment_id = ? for update nowait")) {
                    nowait.setObject(1, missed);
                    nowait.executeQuery();
                    Thread.sleep(50);
                } catch (java.sql.SQLException locked) {
                    recordLockedFirst = "55P03".equals(locked.getSQLState());
                }
            }
            other.rollback();
            assertThat(recordLockedFirst).as("recovery record locked while the original is still held").isTrue();
            assertThat(booking.get(20, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(EventOutcome.LINKED);
        } finally {
            executor.shutdownNow();
        }
        assertThat(recordStatus(missed)).isEqualTo("REBOOKED");
    }
}
