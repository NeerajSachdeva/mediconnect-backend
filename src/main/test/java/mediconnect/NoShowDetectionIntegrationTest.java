package com.mediconnect;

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
import com.mediconnect.recovery.NoShowDetectionService;
import com.mediconnect.recovery.InvalidScanRequestException;
import com.mediconnect.recovery.NoShowScanFailedException;
import com.mediconnect.recovery.ScanAccessDeniedException;
import com.mediconnect.recovery.ScanAlreadyRunningException;
import com.mediconnect.recovery.ScanContext;
import com.mediconnect.recovery.ScanLeaseLostException;
import com.mediconnect.recovery.ScanOutcome;
import com.mediconnect.recovery.ScanSummary;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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

/** Integration tests against a real PostgreSQL with real commits. Synthetic data only. */
@SpringBootTest(properties = "mediconnect.integrations.mode=local")
@ActiveProfiles("test")
class NoShowDetectionIntegrationTest {

    static final Instant NOW = Instant.parse("2026-03-10T12:00:00Z");
    static EmbeddedPostgres pg;

    /** Test hook run before each audit write; throwing from it simulates an audit outage. */
    static final AtomicReference<Consumer<AuditEvent>> AUDIT_HOOK = new AtomicReference<>();

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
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

    @Autowired NoShowDetectionService service;
    @Autowired AppointmentRepository appointments;
    @Autowired JdbcTemplate jdbc;

    UUID clinic;

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE audit_event, inbound_event, outbox_event, care_gap_alert, recovery_outreach, recovery_record, "
                + "scan_checkpoint, appointment CASCADE");
        clinic = UUID.randomUUID();
        AUDIT_HOOK.set(null);
    }

    ScanContext admin() {
        return new ScanContext(clinic, "synthetic-admin", "ADMIN", UUID.randomUUID());
    }

    Appointment save(UUID patient, Instant start, Instant end, AppointmentStatus status) {
        Appointment a = new Appointment(patient, UUID.randomUUID(), clinic, start, end, AppointmentType.IN_PERSON);
        a.setStatus(status);
        if (status == AppointmentStatus.NO_SHOW) {
            a.setNoShowTimestamp(start.plusSeconds(3600));
        }
        return appointments.save(a);
    }

    Appointment ended(UUID patient, long endedMinutesAgo) {
        Instant end = NOW.minus(Duration.ofMinutes(endedMinutesAgo));
        return save(patient, end.minus(Duration.ofMinutes(30)), end, AppointmentStatus.SCHEDULED);
    }

    int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void cancelledAttendedAndFutureAppointmentsAreNeverMarkedAndEndBoundaryIsInclusive() {
        Appointment eligible = ended(UUID.randomUUID(), 60);
        Appointment atBoundary = save(UUID.randomUUID(), NOW.minusSeconds(1800), NOW, AppointmentStatus.SCHEDULED);
        Appointment cancelled = save(UUID.randomUUID(), NOW.minusSeconds(7200), NOW.minusSeconds(3600),
                AppointmentStatus.CANCELLED);
        Appointment cancelledButStillScheduled = ended(UUID.randomUUID(), 50);
        cancelledButStillScheduled.setCancelledAt(NOW.minusSeconds(86400));
        appointments.save(cancelledButStillScheduled);
        Appointment attended = ended(UUID.randomUUID(), 40);
        attended.setAttendedAt(NOW.minusSeconds(3000));
        appointments.save(attended);
        Appointment notEnded = save(UUID.randomUUID(), NOW, NOW.plusSeconds(1800), AppointmentStatus.SCHEDULED);

        ScanSummary summary = service.detectNoShows(admin(), 10, null);

        assertThat(summary.outcome()).isEqualTo(ScanOutcome.COMPLETED);
        assertThat(summary.marked()).isEqualTo(2);
        assertThat(summary.skipped()).isEqualTo(2);
        assertThat(status(eligible)).isEqualTo("NO_SHOW");
        assertThat(status(atBoundary)).isEqualTo("NO_SHOW");
        assertThat(status(cancelled)).isEqualTo("CANCELLED");
        assertThat(status(cancelledButStillScheduled)).isEqualTo("SCHEDULED");
        assertThat(status(attended)).isEqualTo("SCHEDULED");
        assertThat(status(notEnded)).isEqualTo("SCHEDULED");
        Appointment marked = row(eligible);
        assertThat(marked.getNoShowTimestamp()).isEqualTo(NOW);
        assertThat(marked.getRecoveryStatus().name()).isEqualTo("PENDING");
        assertThat(count("select count(*) from recovery_record")).isEqualTo(2);
    }

    @Test
    void chronicThresholdIsThreeIncludingCurrentWithinNinetyDays() {
        // Patient A: 2 prior no-shows inside 90 days + current = 3 -> chronic.
        UUID a = UUID.randomUUID();
        Appointment currentA = ended(a, 60);
        history(a, currentA, Duration.ofDays(10));
        history(a, currentA, Duration.ofDays(80));
        // Patient B: one prior inside, one 1 second outside the window + current = 2 -> not chronic.
        UUID b = UUID.randomUUID();
        Appointment currentB = ended(b, 61);
        history(b, currentB, Duration.ofDays(10));
        history(b, currentB, Duration.ofDays(90).plusSeconds(1));
        // Patient C: prior exactly 90 days before (inclusive) + one inside + current = 3 -> chronic.
        UUID c = UUID.randomUUID();
        Appointment currentC = ended(c, 62);
        history(c, currentC, Duration.ofDays(90));
        history(c, currentC, Duration.ofDays(20));
        // Patient D: a single no-show -> not chronic.
        ended(UUID.randomUUID(), 63);

        ScanSummary summary = service.detectNoShows(admin(), 10, null);

        assertThat(summary.chronicAlerts()).isEqualTo(2);
        assertThat(alertCount(a)).isEqualTo(1);
        assertThat(alertCount(b)).isZero();
        assertThat(alertCount(c)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select no_show_count from care_gap_alert where patient_id = ?",
                Integer.class, a)).isEqualTo(3);
        assertThat(count("select count(*) from outbox_event where event_type = 'CARE_GAP_RAISED'")).isEqualTo(2);
    }

    @Test
    void batchesCommitIndependentlyAndRestartResumesAfterLastSuccessfulCursor() {
        List<Appointment> rows = new ArrayList<>();
        for (int minutesAgo = 100; minutesAgo >= 60; minutesAgo -= 10) { // oldest end time first
            rows.add(ended(UUID.randomUUID(), minutesAgo));
        }
        UUID poisoned = rows.get(2).getId(); // first row of the second batch (batch size 2)
        AtomicReference<UUID> failOn = new AtomicReference<>(poisoned);
        AUDIT_HOOK.set(event -> {
            if (event.getAction() == AuditAction.NO_SHOW_MARKED && event.getResourceId().equals(failOn.get())) {
                throw new IllegalStateException("simulated audit outage");
            }
        });

        assertThatThrownBy(() -> service.detectNoShows(admin(), 2, null))
                .isInstanceOf(NoShowScanFailedException.class);

        // Batch 1 stayed committed although batch 2 failed (and was retried and rolled back each time).
        assertThat(count("select count(*) from appointment where status = 'NO_SHOW'")).isEqualTo(2);
        assertThat(count("select count(*) from recovery_record")).isEqualTo(2);
        assertThat(count("select count(*) from outbox_event")).isEqualTo(4);
        assertThat(jdbc.queryForObject("select last_appointment_id from scan_checkpoint", UUID.class))
                .isEqualTo(rows.get(1).getId());
        assertThat(jdbc.queryForObject("select status from scan_checkpoint", String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select lease_owner from scan_checkpoint", String.class)).isNull();

        failOn.set(null);
        ScanSummary resumed = service.detectNoShows(admin(), 2, null);

        assertThat(resumed.outcome()).isEqualTo(ScanOutcome.COMPLETED);
        assertThat(resumed.scanned()).isEqualTo(3); // only the rows after the durable cursor
        assertThat(resumed.marked()).isEqualTo(3);
        assertThat(count("select count(*) from appointment where status = 'NO_SHOW'")).isEqualTo(5);
        assertThat(count("select count(*) from recovery_record")).isEqualTo(5);
        assertThat(count("select count(*) from outbox_event")).isEqualTo(10);
        assertThat(count("select count(*) from audit_event where action = 'NO_SHOW_MARKED'")).isEqualTo(5);
        assertThat(jdbc.queryForObject("select last_appointment_id from scan_checkpoint", UUID.class)).isNull();
        assertThat(jdbc.queryForObject("select status from scan_checkpoint", String.class)).isEqualTo("COMPLETED");
    }

    @Test
    void rerunningACompletedScanIsIdempotent() {
        ended(UUID.randomUUID(), 90);
        ended(UUID.randomUUID(), 80);
        service.detectNoShows(admin(), 1, null);
        ScanSummary again = service.detectNoShows(admin(), 1, null);

        assertThat(again.marked()).isZero();
        assertThat(count("select count(*) from recovery_record")).isEqualTo(2);
        assertThat(count("select count(*) from outbox_event")).isEqualTo(4);
        assertThat(count("select count(*) from audit_event where action = 'NO_SHOW_MARKED'")).isEqualTo(2);
    }

    @Test
    void partialRunKeepsTheCursorAndTheNextRunResumes() {
        for (int i = 0; i < 4; i++) {
            ended(UUID.randomUUID(), 100 - i * 10);
        }
        ScanSummary first = service.detectNoShows(admin(), 1, 2);
        assertThat(first.outcome()).isEqualTo(ScanOutcome.PARTIAL);
        assertThat(first.marked()).isEqualTo(2);
        assertThat(first.hasMore()).isTrue();
        assertThat(jdbc.queryForObject("select last_appointment_id from scan_checkpoint", UUID.class)).isNotNull();

        ScanSummary second = service.detectNoShows(admin(), 1, null);
        assertThat(second.marked()).isEqualTo(2);
        assertThat(second.scanned()).isEqualTo(2);
        assertThat(second.batches()).isEqualTo(3); // two full batches + one empty batch ending the pass
        assertThat(second.outcome()).isEqualTo(ScanOutcome.COMPLETED);
    }

    @Test
    void secondScanIsRejectedWhileAnotherHoldsTheLease() {
        service.detectNoShows(admin(), 10, null); // creates the checkpoint
        jdbc.update("update scan_checkpoint set lease_owner = 'other-worker', "
                + "lease_expires_at = '2099-01-01T00:00:00Z', status = 'RUNNING'");

        assertThatThrownBy(() -> service.detectNoShows(admin(), 10, null))
                .isInstanceOf(ScanAlreadyRunningException.class);
    }

    @Test
    void expiredLeaseCanBeTakenOver() {
        service.detectNoShows(admin(), 10, null);
        jdbc.update("update scan_checkpoint set lease_owner = 'dead-worker', "
                + "lease_expires_at = '2020-01-01T00:00:00Z', status = 'RUNNING'");
        ended(UUID.randomUUID(), 60);

        assertThat(service.detectNoShows(admin(), 10, null).marked()).isEqualTo(1);
    }

    @Test
    void workerThatLosesItsLeaseMidBatchRollsBackEverything() {
        ended(UUID.randomUUID(), 90);
        ended(UUID.randomUUID(), 80);
        AUDIT_HOOK.set(event -> {
            if (event.getAction() == AuditAction.NO_SHOW_MARKED) {
                jdbc.update("update scan_checkpoint set lease_owner = 'intruder'");
            }
        });

        assertThatThrownBy(() -> service.detectNoShows(admin(), 10, null))
                .isInstanceOf(ScanLeaseLostException.class);

        assertThat(count("select count(*) from appointment where status = 'NO_SHOW'")).isZero();
        assertThat(count("select count(*) from recovery_record")).isZero();
        assertThat(count("select count(*) from outbox_event")).isZero();
        assertThat(count("select count(*) from audit_event where action = 'NO_SHOW_MARKED'")).isZero();
    }

    @Test
    void unauthorizedRoleIsDeniedAndAudited() {
        ScanContext patient = new ScanContext(clinic, "synthetic-user", "PATIENT", UUID.randomUUID());

        assertThatThrownBy(() -> service.detectNoShows(patient, 10, null))
                .isInstanceOf(ScanAccessDeniedException.class);

        assertThat(count("select count(*) from audit_event where action = 'SCAN_ACCESS_DENIED' "
                + "and outcome = 'DENIED'")).isEqualTo(1);
        assertThat(count("select count(*) from scan_checkpoint")).isZero();
    }

    @Test
    void batchSizeIsBounded() {
        assertThatThrownBy(() -> service.detectNoShows(admin(), 0, null))
                .isInstanceOf(InvalidScanRequestException.class);
        assertThatThrownBy(() -> service.detectNoShows(admin(), 501, null))
                .isInstanceOf(InvalidScanRequestException.class);
    }

    @Test
    void otherClinicsAppointmentsAreNeverTouched() {
        UUID otherClinic = UUID.randomUUID();
        Appointment foreign = appointments.save(new Appointment(UUID.randomUUID(), UUID.randomUUID(), otherClinic,
                NOW.minusSeconds(7200), NOW.minusSeconds(3600), AppointmentType.TELEHEALTH));
        ended(UUID.randomUUID(), 60);

        ScanSummary summary = service.detectNoShows(admin(), 10, null);

        assertThat(summary.marked()).isEqualTo(1);
        assertThat(status(foreign)).isEqualTo("SCHEDULED");
    }

    @Test
    void auditEventsCarryActorTimestampAndCorrelationIdButNoPhi() {
        ended(UUID.randomUUID(), 60);
        ScanContext context = admin();
        service.detectNoShows(context, 10, null);

        List<String> actors = jdbc.queryForList(
                "select actor_id from audit_event where action = 'NO_SHOW_MARKED' and occurred_at = ? "
                        + "and correlation_id = ?", String.class, java.sql.Timestamp.from(NOW),
                context.correlationId());
        assertThat(actors).containsExactly("synthetic-admin");
        assertThat(jdbc.queryForObject("select payload::text from outbox_event "
                + "where event_type = 'OUTREACH_REQUESTED'", String.class))
                .doesNotContain("name", "phone", "dob");
    }

    private String status(Appointment a) {
        return jdbc.queryForObject("select status from appointment where id = ?", String.class, a.getId());
    }

    private Appointment row(Appointment a) {
        return appointments.findByIdAndClinicId(a.getId(), clinic).orElseThrow();
    }

    private void history(UUID patient, Appointment current, Duration before) {
        Instant start = current.getScheduledStartTime().minus(before);
        save(patient, start, start.plusSeconds(1800), AppointmentStatus.NO_SHOW);
    }

    private int alertCount(UUID patient) {
        return count("select count(*) from care_gap_alert where patient_id = ?", patient);
    }

    // Regression for review D1: a row left behind the cursor (e.g. skipped while locked) is caught up.
    @Test
    void rowBehindTheCursorIsCaughtUpExactlyOnceAndContradictoryRowsDoNotLoopForever() {
        service.detectNoShows(admin(), 10, null); // creates the checkpoint
        Appointment behind = ended(UUID.randomUUID(), 120);
        Appointment contradictory = ended(UUID.randomUUID(), 110);
        contradictory.setCancelledAt(NOW.minusSeconds(86400));
        appointments.save(contradictory);
        Appointment atCursor = save(UUID.randomUUID(), NOW.minusSeconds(5400), NOW.minusSeconds(3600),
                AppointmentStatus.NO_SHOW);
        Appointment ahead = ended(UUID.randomUUID(), 30);
        jdbc.update("update scan_checkpoint set last_end_time = ?, last_appointment_id = ?",
                java.sql.Timestamp.from(atCursor.getScheduledEndTime()), atCursor.getId());

        ScanSummary summary = service.detectNoShows(admin(), 1, 20);

        assertThat(summary.outcome()).isEqualTo(ScanOutcome.COMPLETED);
        assertThat(summary.marked()).isEqualTo(2);
        assertThat(appointments.findByIdAndClinicId(behind.getId(), clinic).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.NO_SHOW);
        assertThat(appointments.findByIdAndClinicId(ahead.getId(), clinic).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.NO_SHOW);
        assertThat(appointments.findByIdAndClinicId(contradictory.getId(), clinic).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.SCHEDULED);
        assertThat(count("select count(*) from recovery_record")).isEqualTo(2);
        assertThat(count("select count(*) from audit_event where action = 'NO_SHOW_MARKED'")).isEqualTo(2);
        assertThat(count("select count(*) from scan_checkpoint where last_end_time is null")).isEqualTo(1);
    }
}
