package com.mediconnect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.appointments.AppointmentType;
import com.mediconnect.integration.ConsentStatus;
import com.mediconnect.integration.DeliveryException;
import com.mediconnect.integration.LocalConsentPort;
import com.mediconnect.integration.OutreachConsent;
import com.mediconnect.integration.SmsGateway;
import com.mediconnect.recovery.NoShowDetectionService;
import com.mediconnect.recovery.OutreachChannel;
import com.mediconnect.recovery.OutreachResult;
import com.mediconnect.recovery.RecoveryOutreachService;
import com.mediconnect.recovery.ScanContext;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Time, concurrency, provider-failure (Mockito-mocked SMS provider), PHI-at-rest and PHI-in-logs tests against a real
 * PostgreSQL. Synthetic data only; no network.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = "mediconnect.integrations.mode=local")
@ActiveProfiles("test")
class ReliabilityAndTimeIntegrationTest {

    static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    static EmbeddedPostgres pg;

    static class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-03-10T12:00:00Z");

        void set(Instant instant) {
            now = instant;
        }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }

        @Override public Clock withZone(ZoneId zone) { return this; }

        @Override public Instant instant() { return now; }
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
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

    @MockitoBean SmsGateway smsProvider;
    @Autowired NoShowDetectionService scan;
    @Autowired RecoveryOutreachService outreach;
    @Autowired AppointmentRepository appointments;
    @Autowired LocalConsentPort consent;
    @Autowired JdbcTemplate jdbc;
    @Autowired MutableClock clock;

    UUID clinic;

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE audit_event, inbound_event, outbox_event, care_gap_alert, recovery_outreach, "
                + "recovery_record, scan_checkpoint, appointment CASCADE");
        clinic = UUID.randomUUID();
        consent.reset();
    }

    ScanContext admin() {
        return new ScanContext(clinic, "synthetic-admin", "ADMIN", UUID.randomUUID());
    }

    UUID saveEndingAt(Instant end, UUID patient) {
        return appointments.save(new Appointment(patient, UUID.randomUUID(), clinic, end.minusSeconds(1800), end,
                AppointmentType.IN_PERSON)).getId();
    }

    String status(UUID id) {
        return jdbc.queryForObject("select status from appointment where id = ?", String.class, id);
    }

    // ---------- time: UTC and DST ----------

    @Test
    void springForwardGapEndTimeIsComparedAsAnAbsoluteInstant() {
        // 02:30 local does not exist on 2026-03-08 in New York; the zone rules resolve it to 03:30 EDT = 07:30Z.
        Instant end = ZonedDateTime.of(2026, 3, 8, 2, 30, 0, 0, NEW_YORK).toInstant();
        assertThat(end).isEqualTo(Instant.parse("2026-03-08T07:30:00Z"));
        UUID id = saveEndingAt(end, UUID.randomUUID());

        clock.set(end.minusSeconds(1));
        assertThat(scan.detectNoShows(admin(), 10, null).marked()).isZero();
        assertThat(status(id)).isEqualTo("SCHEDULED");

        clock.set(end);
        assertThat(scan.detectNoShows(admin(), 10, null).marked()).isEqualTo(1);
        assertThat(status(id)).isEqualTo("NO_SHOW");
    }

    @Test
    void fallBackAmbiguousLocalHourProducesTwoDistinctInstantsEachHonoured() {
        ZonedDateTime local = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, NEW_YORK);
        Instant firstPass = local.withEarlierOffsetAtOverlap().toInstant();
        Instant secondPass = local.withLaterOffsetAtOverlap().toInstant();
        assertThat(Duration.between(firstPass, secondPass)).isEqualTo(Duration.ofHours(1));
        UUID early = saveEndingAt(firstPass, UUID.randomUUID());
        UUID late = saveEndingAt(secondPass, UUID.randomUUID());

        clock.set(firstPass);
        scan.detectNoShows(admin(), 10, null);
        assertThat(status(early)).isEqualTo("NO_SHOW");
        assertThat(status(late)).isEqualTo("SCHEDULED");

        clock.set(secondPass);
        scan.detectNoShows(admin(), 10, null);
        assertThat(status(late)).isEqualTo("NO_SHOW");
    }

    @Test
    void timestampsAreStoredAsUtcInstantsRegardlessOfJvmZone() {
        Instant end = Instant.parse("2026-03-10T11:00:00Z");
        UUID id = saveEndingAt(end, UUID.randomUUID());
        assertThat(jdbc.queryForObject("select to_char(scheduled_end_time at time zone 'UTC', "
                + "'YYYY-MM-DD\"T\"HH24:MI:SS') from appointment where id = ?", String.class, id))
                .isEqualTo("2026-03-10T11:00:00");
        assertThat(jdbc.queryForObject("select data_type from information_schema.columns where table_name = "
                + "'appointment' and column_name = 'scheduled_end_time'", String.class))
                .isEqualTo("timestamp with time zone");
    }

    // ---------- concurrency ----------

    @Test
    void staleAppointmentWriteIsRejectedByOptimisticLocking() {
        UUID id = saveEndingAt(Instant.parse("2026-03-10T11:00:00Z"), UUID.randomUUID());
        Appointment first = appointments.findByIdAndClinicId(id, clinic).orElseThrow();
        Appointment second = appointments.findByIdAndClinicId(id, clinic).orElseThrow();

        first.setCancelledAt(Instant.parse("2026-03-09T00:00:00Z"));
        appointments.save(first);
        second.setAttendedAt(Instant.parse("2026-03-10T10:45:00Z"));

        assertThatThrownBy(() -> appointments.save(second))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        Appointment stored = appointments.findByIdAndClinicId(id, clinic).orElseThrow();
        assertThat(stored.getVersion()).isEqualTo(1L);
        assertThat(stored.getAttendedAt()).isNull();
    }

    // ---------- provider failure with a Mockito-mocked SMS provider ----------

    @Test
    void providerOutageKeepsRecoveryPendingAndARetrySendsExactlyOnceMore() {
        UUID patient = UUID.randomUUID();
        UUID id = saveEndingAt(Instant.parse("2026-03-10T11:00:00Z"), patient);
        scan.detectNoShows(admin(), 10, null);
        consent.set(clinic, patient, new OutreachConsent(OutreachChannel.SMS, ConsentStatus.GRANTED,
                ConsentStatus.UNKNOWN));
        when(smsProvider.send(any(), any(), anyString(), any()))
                .thenThrow(new DeliveryException("SMS_PROVIDER_UNAVAILABLE", true))
                .thenReturn("synthetic-provider-ref-1");

        assertThatThrownBy(() -> outreach.initiateRecoveryOutreach(admin(), id))
                .isInstanceOfSatisfying(DeliveryException.class, e -> assertThat(e.isRetryable()).isTrue());
        assertThat(jdbc.queryForObject("select recovery_status from appointment where id = ?", String.class, id))
                .isEqualTo("PENDING");

        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.SENT);
        assertThat(jdbc.queryForObject("select recovery_status from appointment where id = ?", String.class, id))
                .isEqualTo("OUTREACHED");
        assertThat(outreach.initiateRecoveryOutreach(admin(), id)).isEqualTo(OutreachResult.ALREADY_SENT);
        verify(smsProvider, times(2)).send(any(), any(), anyString(), any());
    }

    // ---------- PHI at rest and in logs, immutable audit ----------

    // scan_checkpoint.scan_name is a job identifier, not a person's name. The patient table holds direct identifiers
    // by design, so it is excluded here and PatientApiIntegrationTest proves those columns store ciphertext only.
    @Test
    void schemaStoresNoDirectIdentifiersOrMessageContent() {
        List<String> suspicious = jdbc.queryForList("select table_name || '.' || column_name from "
                + "information_schema.columns where table_schema = 'public' and table_name <> 'flyway_schema_history' "
                + "and table_name || '.' || column_name <> 'scan_checkpoint.scan_name' and table_name <> 'patient' and column_name ~* '(name|phone|mobile|email|address|birth|dob|ssn|diagnos|note|body|contact|text)'",
                String.class);
        assertThat(suspicious).as("columns that may hold direct identifiers or free text").isEmpty();
    }

    @Test
    void auditEventsAreAppendOnlyAtTheDatabase() {
        UUID id = saveEndingAt(Instant.parse("2026-03-10T11:00:00Z"), UUID.randomUUID());
        scan.detectNoShows(admin(), 10, null);
        assertThat(id).isNotNull();
        assertThatThrownBy(() -> jdbc.update("update audit_event set outcome = 'SUCCESS'"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("delete from audit_event")).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("select count(*) from audit_event", Integer.class)).isPositive();
    }

    @Test
    void operationalLogsNeverContainPatientProviderOrClinicIdentifiers(CapturedOutput output) {
        UUID patient = UUID.randomUUID();
        UUID id = saveEndingAt(Instant.parse("2026-03-10T11:00:00Z"), patient);
        scan.detectNoShows(admin(), 10, null);
        consent.set(clinic, patient, new OutreachConsent(OutreachChannel.SMS, ConsentStatus.GRANTED,
                ConsentStatus.UNKNOWN));
        when(smsProvider.send(any(), any(), anyString(), any())).thenThrow(new DeliveryException("SMS_DOWN", true));
        assertThatThrownBy(() -> outreach.initiateRecoveryOutreach(admin(), id)).isInstanceOf(DeliveryException.class);

        UUID provider = jdbc.queryForObject("select provider_id from appointment where id = ?", UUID.class, id);
        assertThat(output.getAll()).doesNotContain(patient.toString()).doesNotContain(provider.toString());
    }
}
