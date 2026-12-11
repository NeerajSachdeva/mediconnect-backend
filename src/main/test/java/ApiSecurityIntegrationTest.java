package com.mediconnect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediconnect.JwtTestSupport.Claims;
import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.appointments.AppointmentType;
import com.mediconnect.recovery.RecoveryRecord;
import com.mediconnect.recovery.RecoveryRecordRepository;
import com.mediconnect.recovery.RecoveryStatus;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectEncrypter;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** HTTP-level tests of authentication (401), authorization (403), resource ownership and responses. Synthetic data. */
@SpringBootTest(properties = "mediconnect.integrations.mode=local")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiSecurityIntegrationTest {

    static EmbeddedPostgres pg;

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

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppointmentRepository appointments;
    @Autowired RecoveryRecordRepository records;

    UUID clinicA;
    UUID clinicB;
    UUID patient1;
    UUID patient2;
    UUID doctor1;
    UUID doctor2;
    UUID apptOfPatient1;

    @BeforeEach
    void data() {
        jdbc.execute("TRUNCATE audit_event, inbound_event, outbox_event, care_gap_alert, recovery_outreach, "
                + "recovery_record, scan_checkpoint, appointment CASCADE");
        clinicA = UUID.randomUUID();
        clinicB = UUID.randomUUID();
        patient1 = UUID.randomUUID();
        patient2 = UUID.randomUUID();
        doctor1 = UUID.randomUUID();
        doctor2 = UUID.randomUUID();
        apptOfPatient1 = noShow(clinicA, patient1, doctor1, Instant.parse("2026-03-01T10:00:00Z"));
    }

    // ---------- helpers ----------

    UUID noShow(UUID clinic, UUID patient, UUID doctor, Instant noShowAt) {
        Appointment a = new Appointment(patient, doctor, clinic, noShowAt.minusSeconds(3600),
                noShowAt.minusSeconds(1800), AppointmentType.IN_PERSON);
        a.setStatus(AppointmentStatus.NO_SHOW);
        a.setNoShowTimestamp(noShowAt);
        a.setRecoveryStatus(RecoveryStatus.PENDING);
        UUID id = appointments.save(a).getId();
        records.save(new RecoveryRecord(id, clinic, patient, noShowAt, noShowAt.plus(Duration.ofDays(7))));
        return id;
    }

    Claims patient(UUID clinic, UUID patient) {
        return new Claims("PATIENT", patient.toString(), clinic, "recovery:read");
    }

    Claims clinician(UUID clinic, UUID provider) {
        return new Claims("CLINICIAN", provider.toString(), clinic, "recovery:read");
    }

    Claims admin(UUID clinic) {
        return new Claims("ADMIN", "synthetic-admin", clinic, "scan:run analytics:read");
    }

    Claims scheduler(UUID clinic) {
        return new Claims("SCHEDULER", "synthetic-scheduler", clinic, "scan:run");
    }

    MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    MockHttpServletRequestBuilder recoveryOf(UUID appointment, String token) {
        return withToken(get("/appointments/{id}/recovery", appointment), token);
    }

    MockHttpServletRequestBuilder scan(String token, String body) {
        return withToken(post("/scan/no-shows"), token).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    MockHttpServletRequestBuilder analytics(String token, String query) {
        return withToken(get("/analytics/no-shows?" + query), token);
    }

    int audits(String action) {
        return jdbc.queryForObject("select count(*) from audit_event where action = ?", Integer.class, action);
    }

    void assertErrorBody(MvcResult result, String code) throws Exception {
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("code").asText()).isEqualTo(code);
        assertThat(body.get("message").asText()).isNotBlank();
        assertThat(UUID.fromString(body.get("correlationId").asText())).isNotNull();
        assertThat(Instant.parse(body.get("timestamp").asText())).isNotNull();
        assertThat(body.size()).isEqualTo(4);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("Exception", "at com.", "SELECT");
        assertThat(result.getResponse().getHeader("X-Correlation-Id")).isEqualTo(body.get("correlationId").asText());
    }

    void expect401(MockHttpServletRequestBuilder request, String code) throws Exception {
        assertErrorBody(mvc.perform(request).andExpect(status().isUnauthorized()).andReturn(), code);
    }

    void expect403(MockHttpServletRequestBuilder request) throws Exception {
        assertErrorBody(mvc.perform(request).andExpect(status().isForbidden()).andReturn(), "ACCESS_DENIED");
    }

    // ---------- authentication: 401 ----------

    @Test
    void missingTokenIsUnauthorizedOnEveryRoute() throws Exception {
        expect401(post("/scan/no-shows").contentType(MediaType.APPLICATION_JSON).content("{}"), "AUTH_TOKEN_MISSING");
        expect401(get("/appointments/{id}/recovery", apptOfPatient1), "AUTH_TOKEN_MISSING");
        expect401(get("/analytics/no-shows?from=2026-03-01&to=2026-03-08"), "AUTH_TOKEN_MISSING");
        expect401(get("/unknown"), "AUTH_TOKEN_MISSING");
    }

    @Test
    void invalidTokensAreRejectedWithCodedUnauthorized() throws Exception {
        Instant now = Instant.now();
        String valid = patient(clinicA, patient1).rs256();
        String tampered = valid.substring(0, valid.length() - 6) + (valid.endsWith("AAAAAA") ? "BBBBBB" : "AAAAAA");
        record Case(String name, String token, String code) {
        }
        List<Case> cases = List.of(
                new Case("expired", patient(clinicA, patient1).with("exp", now.minus(Duration.ofMinutes(10)))
                        .with("iat", now.minus(Duration.ofMinutes(20))).rs256(), "AUTH_TOKEN_EXPIRED"),
                new Case("not yet valid", patient(clinicA, patient1).with("nbf", now.plus(Duration.ofMinutes(10)))
                        .rs256(), "AUTH_TOKEN_NOT_YET_VALID"),
                new Case("issued in the future", patient(clinicA, patient1).with("iat", now.plus(Duration.ofMinutes(10)))
                        .rs256(), "AUTH_TOKEN_INVALID"),
                new Case("malformed", "not-a-jwt", "AUTH_TOKEN_INVALID"),
                new Case("garbage segments", "a.b.c", "AUTH_TOKEN_INVALID"),
                new Case("alg none", patient(clinicA, patient1).algNone(), "AUTH_TOKEN_INVALID"),
                new Case("HS256 key confusion", patient(clinicA, patient1).hs256WithPublicKeyAsSecret(),
                        "AUTH_TOKEN_INVALID"),
                new Case("RS384 with the trusted key", patient(clinicA, patient1)
                        .sign(JWSAlgorithm.RS384, JwtTestSupport.TRUSTED), "AUTH_TOKEN_INVALID"),
                new Case("untrusted signing key", patient(clinicA, patient1).signedBy(JwtTestSupport.UNTRUSTED),
                        "AUTH_TOKEN_INVALID"),
                new Case("tampered signature", tampered, "AUTH_TOKEN_INVALID"),
                new Case("wrong issuer", patient(clinicA, patient1).with("iss", "https://evil.test").rs256(),
                        "AUTH_TOKEN_INVALID"),
                new Case("wrong audience", patient(clinicA, patient1).with("aud", "other-api").rs256(),
                        "AUTH_TOKEN_INVALID"),
                new Case("missing exp", patient(clinicA, patient1).without("exp").rs256(), "AUTH_CLAIMS_MISSING"),
                new Case("missing iat", patient(clinicA, patient1).without("iat").rs256(), "AUTH_CLAIMS_MISSING"),
                new Case("missing nbf", patient(clinicA, patient1).without("nbf").rs256(), "AUTH_CLAIMS_MISSING"),
                new Case("missing clinic_id", patient(clinicA, patient1).without("clinic_id").rs256(),
                        "AUTH_CLAIMS_MISSING"),
                new Case("clinic_id not a uuid", patient(clinicA, patient1).with("clinic_id", "clinic-a").rs256(),
                        "AUTH_CLAIMS_MISSING"),
                new Case("missing role", patient(clinicA, patient1).without("role").rs256(), "AUTH_CLAIMS_MISSING"),
                new Case("unknown role", patient(clinicA, patient1).with("role", "SUPERUSER").rs256(),
                        "AUTH_CLAIMS_MISSING"),
                new Case("missing scope", patient(clinicA, patient1).without("scope").rs256(), "AUTH_CLAIMS_MISSING"),
                new Case("missing sub", patient(clinicA, patient1).without("sub").rs256(), "AUTH_CLAIMS_MISSING"),
                new Case("patient sub not a uuid", patient(clinicA, patient1).with("sub", "p1").rs256(),
                        "AUTH_CLAIMS_MISSING"));
        for (Case c : cases) {
            try {
                expect401(recoveryOf(apptOfPatient1, c.token()), c.code());
            } catch (AssertionError e) {
                throw new AssertionError("case: " + c.name(), e);
            }
        }
        assertThat(valid).isNotBlank();
    }

    @Test
    void encryptedJweTokensAreRejectedWithCodedUnauthorized() throws Exception {
        String signedJwt = patient(clinicA, patient1).rs256();
        var jwe = new JWEObject(new JWEHeader(JWEAlgorithm.DIR, EncryptionMethod.A256GCM), new Payload(signedJwt));
        jwe.encrypt(new DirectEncrypter(new byte[32]));

        expect401(recoveryOf(apptOfPatient1, jwe.serialize()), "AUTH_TOKEN_INVALID");
    }

    @Test
    void tokenInQueryStringOrNonBearerSchemeIsNotAccepted() throws Exception {
        String token = patient(clinicA, patient1).rs256();
        expect401(get("/appointments/{id}/recovery?access_token=" + token, apptOfPatient1), "AUTH_TOKEN_MISSING");
        expect401(get("/appointments/{id}/recovery", apptOfPatient1).header("Authorization", "Basic " + token),
                "AUTH_TOKEN_MISSING");
    }

    // ---------- POST /scan/no-shows ----------

    @Test
    void patientAndOtherNonAdminRolesCannotRunScansAndTheDenialIsAudited() throws Exception {
        expect403(scan(patient(clinicA, patient1).rs256(), "{}"));
        expect403(scan(clinician(clinicA, doctor1).rs256(), "{}"));
        // Right role but missing scope, and a scope on the wrong role.
        expect403(scan(new Claims("ADMIN", "a", clinicA, "analytics:read").rs256(), "{}"));
        expect403(scan(new Claims("PATIENT", patient1.toString(), clinicA, "scan:run").rs256(), "{}"));

        assertThat(audits("API_ACCESS_DENIED")).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from scan_checkpoint", Integer.class)).isZero();
    }

    @Test
    void adminAndSchedulerScanOnlyTheirOwnClinicAndGetAStructuredResult() throws Exception {
        Instant end = Instant.now().minus(Duration.ofHours(1));
        UUID dueA = scheduled(clinicA, end);
        UUID dueB = scheduled(clinicB, end);

        mvc.perform(scan(admin(clinicA).rs256(), "{\"batchSize\": 10, \"maxBatches\": 5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.marked").value(1))
                .andExpect(jsonPath("$.scanned").value(1))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.scanRunId").isNotEmpty())
                .andExpect(jsonPath("$.clinicId").doesNotExist());

        assertThat(statusOf(dueA)).isEqualTo("NO_SHOW");
        assertThat(statusOf(dueB)).isEqualTo("SCHEDULED");
        assertThat(audits("SCAN_COMPLETED")).isEqualTo(1);

        // A client-supplied clinic, in the query or the body, never changes the scope.
        mvc.perform(withToken(post("/scan/no-shows?clinicId=" + clinicB), scheduler(clinicA).rs256())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        assertThat(statusOf(dueB)).isEqualTo("SCHEDULED");
        expect400(scan(scheduler(clinicA).rs256(), "{\"clinicId\": \"" + clinicB + "\"}"));
        mvc.perform(scan(scheduler(clinicB).rs256(), "")).andExpect(status().isOk());
        assertThat(statusOf(dueB)).isEqualTo("NO_SHOW");
    }

    @Test
    void scanRejectsUnknownFieldsBadValuesAndWrongTypes() throws Exception {
        String token = admin(clinicA).rs256();
        expect400(scan(token, "{\"batchSize\": 10, \"cursor\": \"x\"}"));
        expect400(scan(token, "{\"lastAppointmentId\": \"" + UUID.randomUUID() + "\"}"));
        expect400(scan(token, "{\"batchSize\": 0}"));
        expect400(scan(token, "{\"batchSize\": 501}"));
        expect400(scan(token, "{\"maxBatches\": 0}"));
        expect400(scan(token, "{\"maxBatches\": 1001}"));
        expect400(scan(token, "{\"batchSize\": \"ten\"}"));
        expect400(scan(token, "{not json"));
        mvc.perform(withToken(post("/scan/no-shows"), token).contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType());
    }

    private void expect400(MockHttpServletRequestBuilder request) throws Exception {
        assertErrorBody(mvc.perform(request).andExpect(status().isBadRequest()).andReturn(), "VALIDATION_ERROR");
    }

    private UUID scheduled(UUID clinic, Instant end) {
        Appointment a = new Appointment(UUID.randomUUID(), UUID.randomUUID(), clinic, end.minusSeconds(1800), end,
                AppointmentType.IN_PERSON);
        return appointments.save(a).getId();
    }

    private String statusOf(UUID appointment) {
        return jdbc.queryForObject("select status from appointment where id = ?", String.class, appointment);
    }

    // ---------- GET /appointments/{id}/recovery ----------

    @Test
    void owningPatientReadsOnlyTheWhitelistedFieldsAndTheAccessIsAudited() throws Exception {
        MvcResult result = mvc.perform(recoveryOf(apptOfPatient1, patient(clinicA, patient1).rs256()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.appointmentId").value(apptOfPatient1.toString()))
                .andExpect(jsonPath("$.status").value("NO_SHOW"))
                .andExpect(jsonPath("$.recoveryStatus").value("PENDING"))
                .andExpect(jsonPath("$.noShowTimestamp").value("2026-03-01T10:00:00Z"))
                .andExpect(jsonPath("$.recoveryWindowEnd").value("2026-03-08T10:00:00Z"))
                .andReturn();

        Set<String> fields = new HashSet<>();
        json.readTree(result.getResponse().getContentAsString()).fieldNames().forEachRemaining(fields::add);
        assertThat(fields).containsExactlyInAnyOrder("appointmentId", "status", "recoveryStatus", "noShowTimestamp",
                "recoveryOutreachTimestamp", "rebookedAppointmentId", "recoveryWindowEnd");
        assertThat(result.getResponse().getContentAsString()).doesNotContain(patient1.toString(),
                doctor1.toString(), clinicA.toString());
        assertThat(audits("RECOVERY_STATUS_READ")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select actor_id from audit_event where action = 'RECOVERY_STATUS_READ'",
                String.class)).isEqualTo(patient1.toString());
    }

    @Test
    void patientBCannotReadPatientAsAppointmentInTheSameClinic() throws Exception {
        expect403(recoveryOf(apptOfPatient1, patient(clinicA, patient2).rs256()));
        assertThat(audits("API_ACCESS_DENIED")).isEqualTo(1);
        assertThat(audits("RECOVERY_STATUS_READ")).isZero();
    }

    @Test
    void clinicBCallersCannotReadClinicAAppointmentsAndAClinicAClaimDoesNotHelpANonOwner() throws Exception {
        // Real owner id but a token for clinic B: the appointment is not visible in clinic B.
        expect403(recoveryOf(apptOfPatient1, patient(clinicB, patient1).rs256()));
        expect403(recoveryOf(apptOfPatient1, clinician(clinicB, doctor1).rs256()));
        // Clinic A token of an unrelated patient.
        expect403(recoveryOf(apptOfPatient1, patient(clinicA, UUID.randomUUID()).rs256()));
    }

    @Test
    void onlyTheAssignedClinicianInTheSameClinicMayRead() throws Exception {
        mvc.perform(recoveryOf(apptOfPatient1, clinician(clinicA, doctor1).rs256())).andExpect(status().isOk());
        expect403(recoveryOf(apptOfPatient1, clinician(clinicA, doctor2).rs256()));
    }

    @Test
    void adminSchedulerAndMissingScopeCannotReadRecoveryStatus() throws Exception {
        expect403(recoveryOf(apptOfPatient1, admin(clinicA).rs256()));
        expect403(recoveryOf(apptOfPatient1, scheduler(clinicA).rs256()));
        expect403(recoveryOf(apptOfPatient1,
                new Claims("PATIENT", patient1.toString(), clinicA, "analytics:read").rs256()));
    }

    @Test
    void unknownAppointmentIsIndistinguishableFromAForbiddenOne() throws Exception {
        MvcResult unknown = mvc.perform(recoveryOf(UUID.randomUUID(), patient(clinicA, patient1).rs256()))
                .andExpect(status().isForbidden()).andReturn();
        MvcResult foreign = mvc.perform(recoveryOf(apptOfPatient1, patient(clinicA, patient2).rs256()))
                .andExpect(status().isForbidden()).andReturn();
        assertThat(json.readTree(unknown.getResponse().getContentAsString()).get("code"))
                .isEqualTo(json.readTree(foreign.getResponse().getContentAsString()).get("code"));
        assertThat(json.readTree(unknown.getResponse().getContentAsString()).get("message"))
                .isEqualTo(json.readTree(foreign.getResponse().getContentAsString()).get("message"));
        mvc.perform(withToken(get("/appointments/not-a-uuid/recovery"), patient(clinicA, patient1).rs256()))
                .andExpect(status().isBadRequest());
    }

    // ---------- GET /analytics/no-shows ----------

    @Test
    void nonAdminsCannotReadAnalytics() throws Exception {
        String q = "from=2026-03-01&to=2026-03-08";
        expect403(analytics(patient(clinicA, patient1).rs256(), q));
        expect403(analytics(clinician(clinicA, doctor1).rs256(), q));
        expect403(analytics(scheduler(clinicA).rs256(), q));
        expect403(analytics(new Claims("ADMIN", "a", clinicA, "scan:run").rs256(), q));
        assertThat(audits("API_ACCESS_DENIED")).isEqualTo(4);
        assertThat(audits("ANALYTICS_READ")).isZero();
    }

    @Test
    void analyticsAreClinicScopedAggregatesWithKeysetPagination() throws Exception {
        // Clinic A: day1 (already from setup) + day2 x2 + day3 + day4 + day5. Clinic B must never appear.
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-02T09:00:00Z"));
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-02T11:00:00Z"));
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-03T10:00:00Z"));
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-04T23:59:59Z"));
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-05T00:00:00Z"));
        noShow(clinicB, patient2, doctor1, Instant.parse("2026-03-02T10:00:00Z"));
        String token = admin(clinicA).rs256();

        List<String> days = new ArrayList<>();
        long total = 0;
        String cursor = null;
        int pages = 0;
        do {
            String q = "from=2026-03-01&to=2026-03-06&limit=2" + (cursor == null ? "" : "&cursor=" + cursor);
            MvcResult result = mvc.perform(analytics(token, q)).andExpect(status().isOk()).andReturn();
            JsonNode page = json.readTree(result.getResponse().getContentAsString());
            for (JsonNode item : page.get("items")) {
                days.add(item.get("date").asText());
                total += item.get("noShows").asLong();
                assertThat(item.get("recoveryRate").asDouble()).isZero();
            }
            assertThat(page.get("items").size()).isLessThanOrEqualTo(2);
            cursor = page.get("nextCursor").isNull() ? null : page.get("nextCursor").asText();
            assertThat(page.get("hasMore").asBoolean()).isEqualTo(cursor != null);
            assertThat(result.getResponse().getContentAsString()).doesNotContain(patient1.toString(),
                    clinicA.toString(), apptOfPatient1.toString());
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(days).containsExactly("2026-03-01", "2026-03-02", "2026-03-03", "2026-03-04", "2026-03-05");
        assertThat(total).isEqualTo(6);
        assertThat(pages).isEqualTo(3);
        assertThat(audits("ANALYTICS_READ")).isEqualTo(3);
    }

    @Test
    void analyticsCursorsAreBoundToTheClinicAndRangeAndTamperProof() throws Exception {
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-02T09:00:00Z"));
        noShow(clinicA, patient2, doctor1, Instant.parse("2026-03-03T09:00:00Z"));
        String range = "from=2026-03-01&to=2026-03-06&limit=1";
        MvcResult first = mvc.perform(analytics(admin(clinicA).rs256(), range)).andExpect(status().isOk())
                .andReturn();
        String cursor = json.readTree(first.getResponse().getContentAsString()).get("nextCursor").asText();

        assertErrorBody(mvc.perform(analytics(admin(clinicB).rs256(), range + "&cursor=" + cursor))
                .andExpect(status().isBadRequest()).andReturn(), "INVALID_CURSOR");
        assertErrorBody(mvc.perform(analytics(admin(clinicA).rs256(),
                "from=2026-03-01&to=2026-03-07&limit=1&cursor=" + cursor)).andExpect(status().isBadRequest())
                .andReturn(), "INVALID_CURSOR");
        String tampered = cursor.substring(0, cursor.length() - 2) + "xx";
        for (String bad : List.of(tampered, "garbage", "a.b", cursor.substring(0, cursor.indexOf('.')))) {
            assertErrorBody(mvc.perform(analytics(admin(clinicA).rs256(), range + "&cursor=" + bad))
                    .andExpect(status().isBadRequest()).andReturn(), "INVALID_CURSOR");
        }
        mvc.perform(analytics(admin(clinicA).rs256(), range + "&cursor=" + cursor)).andExpect(status().isOk());
    }

    @Test
    void analyticsValidateLimitAndDateRange() throws Exception {
        String token = admin(clinicA).rs256();
        for (String bad : List.of("0", "101", "-1")) {
            assertErrorBody(mvc.perform(analytics(token, "from=2026-03-01&to=2026-03-08&limit=" + bad))
                    .andExpect(status().isBadRequest()).andReturn(), "INVALID_LIMIT");
        }
        for (String bad : List.of("from=2026-03-08&to=2026-03-01", "from=2026-03-01&to=2026-03-01",
                "from=2020-01-01&to=2026-03-01")) {
            assertErrorBody(mvc.perform(analytics(token, bad)).andExpect(status().isBadRequest()).andReturn(),
                    "INVALID_DATE_RANGE");
        }
        for (String bad : List.of("from=2026-03-01", "from=yesterday&to=2026-03-08", "to=2026-03-08",
                "from=2026-03-01&to=2026-03-08&limit=abc")) {
            assertErrorBody(mvc.perform(analytics(token, bad)).andExpect(status().isBadRequest()).andReturn(),
                    "VALIDATION_ERROR");
        }
    }

    @Test
    void methodsOtherThanTheDocumentedOnesAreNotReachable() throws Exception {
        String admin = admin(clinicA).rs256();
        expect403(withToken(post("/analytics/no-shows"), admin));
        expect403(withToken(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/appointments/{id}/recovery", apptOfPatient1), admin));
        expect403(withToken(get("/scan/no-shows"), admin));
    }

    // Regression for review D3: claim presence must not be observable before the signature is verified.
    @Test
    void unauthenticatedCallersCannotProbeClaimsBeforeTheSignatureIsVerified() throws Exception {
        String untrustedWithoutExp = patient(clinicA, patient1).without("exp").signedBy(JwtTestSupport.UNTRUSTED);
        String untrustedWithoutIat = patient(clinicA, patient1).without("iat").signedBy(JwtTestSupport.UNTRUSTED);
        String hs256WithoutNbf = patient(clinicA, patient1).without("nbf").hs256WithPublicKeyAsSecret();
        String algNoneWithoutExp = patient(clinicA, patient1).without("exp").algNone();

        for (String token : List.of(untrustedWithoutExp, untrustedWithoutIat, hs256WithoutNbf, algNoneWithoutExp)) {
            expect401(recoveryOf(apptOfPatient1, token), "AUTH_TOKEN_INVALID");
        }
        expect401(recoveryOf(apptOfPatient1, patient(clinicA, patient1).without("iat").rs256()),
                "AUTH_CLAIMS_MISSING");
    }
}
