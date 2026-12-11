package com.mediconnect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediconnect.JwtTestSupport.Claims;
import com.mediconnect.appointments.Appointment;
import com.mediconnect.appointments.AppointmentRepository;
import com.mediconnect.appointments.AppointmentType;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.time.Instant;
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

/**
 * Patient CRUD over HTTP against a real (embedded) PostgreSQL: DTO whitelisting, validation, encryption at rest, soft
 * delete, optimistic locking, BOLA / cross-clinic isolation, role and scope rules, and audit. Synthetic data only.
 */
@SpringBootTest(properties = "mediconnect.integrations.mode=local")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PatientApiIntegrationTest {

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

    static final String BODY = """
            {"givenName":"Testy","familyName":"Synthetic","dateOfBirth":"1990-01-02","phoneNumber":"+15550000001"}""";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired AppointmentRepository appointments;

    UUID clinicA;
    UUID clinicB;

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE audit_event, patient, appointment CASCADE");
        clinicA = UUID.randomUUID();
        clinicB = UUID.randomUUID();
    }

    // ---------- helpers ----------

    String admin(UUID clinic) {
        return new Claims("ADMIN", "synthetic-admin", clinic, "patient:read patient:write").rs256();
    }

    String patientToken(UUID clinic, UUID patient) {
        return new Claims("PATIENT", patient.toString(), clinic, "patient:read").rs256();
    }

    String clinicianToken(UUID clinic, UUID provider) {
        return new Claims("CLINICIAN", provider.toString(), clinic, "patient:read").rs256();
    }

    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String token, String body) {
        return auth(request, token).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    JsonNode read(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    UUID create(UUID clinic) throws Exception {
        MvcResult created = mvc.perform(json(post("/patients"), admin(clinic), BODY)).andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(read(created).get("id").asText());
    }

    String update(String given, long version) {
        return "{\"givenName\":\"" + given + "\",\"familyName\":\"Synthetic\",\"dateOfBirth\":\"1990-01-02\","
                + "\"phoneNumber\":\"+15550000002\",\"version\":" + version + "}";
    }

    int audits(String action, String outcome) {
        return jdbc.queryForObject("select count(*) from audit_event where action = ? and outcome = ?",
                Integer.class, action, outcome);
    }

    void assertCode(MvcResult result, String code) throws Exception {
        JsonNode body = read(result);
        assertThat(body.get("code").asText()).isEqualTo(code);
        assertThat(body.get("correlationId").asText()).isNotBlank();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("Testy", "Synthetic", "at com.");
    }

    // ---------- create / read ----------

    @Test
    void adminCreatesAndReadsAPatientAndTheClinicComesFromTheToken() throws Exception {
        MvcResult created = mvc.perform(json(post("/patients"), admin(clinicA), BODY))
                .andExpect(status().isCreated()).andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.givenName").value("Testy")).andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.createdAt").exists()).andExpect(jsonPath("$.updatedAt").exists())
                .andExpect(jsonPath("$.clinicId").doesNotExist()).andExpect(jsonPath("$.deletedAt").doesNotExist())
                .andReturn();
        UUID id = UUID.fromString(read(created).get("id").asText());
        assertThat(jdbc.queryForObject("select clinic_id from patient where id = ?", UUID.class, id))
                .isEqualTo(clinicA);

        mvc.perform(auth(get("/patients/{id}", id), admin(clinicA))).andExpect(status().isOk())
                .andExpect(jsonPath("$.familyName").value("Synthetic"))
                .andExpect(jsonPath("$.dateOfBirth").value("1990-01-02"));
        assertThat(audits("PATIENT_CREATED", "SUCCESS")).isEqualTo(1);
        assertThat(audits("PATIENT_READ", "SUCCESS")).isEqualTo(1);
    }

    @Test
    void directIdentifiersAreEncryptedAtRestAndAuditHoldsNoPhi() throws Exception {
        UUID id = create(clinicA);
        var row = jdbc.queryForMap("select given_name, family_name, date_of_birth, phone_number from patient "
                + "where id = ?", id);
        row.values().forEach(v -> assertThat((String) v).startsWith("v1:").doesNotContain("Testy", "Synthetic",
                "1990", "5550000"));
        String audit = jdbc.queryForList("select * from audit_event").toString();
        assertThat(audit).doesNotContain("Testy", "Synthetic", "1990-01-02", "5550000");
    }

    // ---------- DTO whitelisting and validation ----------

    @Test
    void massAssignmentAndUnknownFieldsAreRejected() throws Exception {
        for (String extra : new String[] { "\"clinicId\":\"" + clinicB + "\"", "\"id\":\"" + UUID.randomUUID() + "\"",
                "\"deletedAt\":\"2026-01-01T00:00:00Z\"", "\"version\":5", "\"role\":\"ADMIN\"" }) {
            String body = BODY.substring(0, BODY.length() - 1) + "," + extra + "}";
            MvcResult result = mvc.perform(json(post("/patients"), admin(clinicA), body))
                    .andExpect(status().isBadRequest()).andReturn();
            assertCode(result, "VALIDATION_ERROR");
        }
        assertThat(jdbc.queryForObject("select count(*) from patient", Integer.class)).isZero();
    }

    @Test
    void invalidInputIsRejectedWithAMachineReadableCode() throws Exception {
        String[] bad = {
                "{\"givenName\":\" \",\"familyName\":\"S\",\"dateOfBirth\":\"1990-01-02\"}",
                "{\"givenName\":\"T\",\"familyName\":\"S\",\"dateOfBirth\":\"2999-01-02\"}",
                "{\"givenName\":\"T\",\"familyName\":\"S\",\"dateOfBirth\":\"1990-01-02\",\"phoneNumber\":\"abc\"}",
                "{\"givenName\":\"T\",\"familyName\":\"S\"}", "not json" };
        for (String body : bad) {
            assertCode(mvc.perform(json(post("/patients"), admin(clinicA), body)).andExpect(status().isBadRequest())
                    .andReturn(), "VALIDATION_ERROR");
        }
    }

    // ---------- update and optimistic locking ----------

    @Test
    void updateChangesFieldsBumpsTheVersionAndRejectsAStaleVersion() throws Exception {
        UUID id = create(clinicA);
        mvc.perform(json(put("/patients/{id}", id), admin(clinicA), update("Renamed", 0)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.givenName").value("Renamed"))
                .andExpect(jsonPath("$.version").value(1));
        MvcResult stale = mvc.perform(json(put("/patients/{id}", id), admin(clinicA), update("Lost", 0)))
                .andExpect(status().isConflict()).andReturn();
        assertCode(stale, "PATIENT_VERSION_CONFLICT");
        mvc.perform(auth(get("/patients/{id}", id), admin(clinicA))).andExpect(jsonPath("$.givenName").value("Renamed"));
        assertThat(audits("PATIENT_UPDATED", "SUCCESS")).isEqualTo(1);
        assertThat(audits("PATIENT_UPDATED", "FAILURE")).isEqualTo(1);
    }

    // ---------- soft delete ----------

    @Test
    void deleteIsSoftExcludesTheRecordFromReadsAndIsNotRepeatable() throws Exception {
        UUID id = create(clinicA);
        mvc.perform(auth(delete("/patients/{id}", id), admin(clinicA))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from patient where id = ? and deleted_at is not null",
                Integer.class, id)).isEqualTo(1);

        assertCode(mvc.perform(auth(get("/patients/{id}", id), admin(clinicA))).andExpect(status().isNotFound())
                .andReturn(), "PATIENT_NOT_FOUND");
        mvc.perform(auth(get("/patients/{id}", id), patientToken(clinicA, id))).andExpect(status().isForbidden());
        mvc.perform(json(put("/patients/{id}", id), admin(clinicA), update("X", 1))).andExpect(status().isNotFound());
        mvc.perform(auth(delete("/patients/{id}", id), admin(clinicA))).andExpect(status().isNotFound());
        assertThat(audits("PATIENT_DELETED", "SUCCESS")).isEqualTo(1);
    }

    // ---------- BOLA, cross-clinic, roles and scopes ----------

    @Test
    void patientAReadsOwnRecordButNotPatientBAndTheDenialIsAudited() throws Exception {
        UUID a = create(clinicA);
        UUID b = create(clinicA);
        mvc.perform(auth(get("/patients/{id}", a), patientToken(clinicA, a))).andExpect(status().isOk());
        MvcResult denied = mvc.perform(auth(get("/patients/{id}", b), patientToken(clinicA, a)))
                .andExpect(status().isForbidden()).andReturn();
        assertCode(denied, "ACCESS_DENIED");
        assertThat(audits("PATIENT_ACCESS_DENIED", "DENIED")).isEqualTo(1);
    }

    @Test
    void anotherClinicsAdminAndPatientCannotReadChangeOrDeleteTheRecord() throws Exception {
        UUID id = create(clinicA);
        mvc.perform(auth(get("/patients/{id}", id), admin(clinicB))).andExpect(status().isNotFound());
        mvc.perform(json(put("/patients/{id}", id), admin(clinicB), update("Hacked", 0)))
                .andExpect(status().isNotFound());
        mvc.perform(auth(delete("/patients/{id}", id), admin(clinicB))).andExpect(status().isNotFound());
        mvc.perform(auth(get("/patients/{id}", id), patientToken(clinicB, id))).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from patient where id = ? and deleted_at is null "
                + "and version = 0", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void clinicianReadsOnlyPatientsTheyTreatInTheirOwnClinic() throws Exception {
        UUID id = create(clinicA);
        UUID provider = UUID.randomUUID();
        mvc.perform(auth(get("/patients/{id}", id), clinicianToken(clinicA, provider)))
                .andExpect(status().isForbidden());
        Instant start = Instant.parse("2026-03-01T10:00:00Z");
        appointments.save(new Appointment(id, provider, clinicA, start, start.plusSeconds(1800),
                AppointmentType.IN_PERSON));
        mvc.perform(auth(get("/patients/{id}", id), clinicianToken(clinicA, provider))).andExpect(status().isOk());
        mvc.perform(auth(get("/patients/{id}", id), clinicianToken(clinicA, UUID.randomUUID())))
                .andExpect(status().isForbidden());
        mvc.perform(auth(get("/patients/{id}", id), clinicianToken(clinicB, provider)))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonAdminsCannotWriteAndScopesAreRequired() throws Exception {
        UUID id = create(clinicA);
        String patient = patientToken(clinicA, id);
        String clinician = clinicianToken(clinicA, UUID.randomUUID());
        String scheduler = new Claims("SCHEDULER", "synthetic-scheduler", clinicA, "patient:read patient:write").rs256();
        String adminNoWrite = new Claims("ADMIN", "synthetic-admin", clinicA, "patient:read").rs256();
        String adminNoRead = new Claims("ADMIN", "synthetic-admin", clinicA, "patient:write").rs256();
        for (String token : new String[] { patient, clinician, scheduler, adminNoWrite }) {
            assertCode(mvc.perform(json(post("/patients"), token, BODY)).andExpect(status().isForbidden()).andReturn(),
                    "ACCESS_DENIED");
            mvc.perform(json(put("/patients/{id}", id), token, update("X", 0))).andExpect(status().isForbidden());
            mvc.perform(auth(delete("/patients/{id}", id), token)).andExpect(status().isForbidden());
        }
        mvc.perform(auth(get("/patients/{id}", id), scheduler)).andExpect(status().isForbidden());
        mvc.perform(auth(get("/patients/{id}", id), adminNoRead)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from patient where deleted_at is null and version = 0",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void missingOrInvalidTokensGet401NotForbidden() throws Exception {
        UUID id = create(clinicA);
        assertCode(mvc.perform(get("/patients/{id}", id)).andExpect(status().isUnauthorized()).andReturn(),
                "AUTH_TOKEN_MISSING");
        mvc.perform(auth(get("/patients/{id}", id), new Claims("ADMIN", "synthetic-admin", clinicA, "patient:read")
                .with("exp", Instant.now().minusSeconds(600)).rs256())).andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/patients/{id}", id), new Claims("ADMIN", "synthetic-admin", clinicA, "patient:read")
                .algNone())).andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/patients/{id}", id), "garbage")).andExpect(status().isUnauthorized());
    }

    @Test
    void listAndPatchAreNotExposed() throws Exception {
        mvc.perform(auth(get("/patients"), admin(clinicA))).andExpect(status().isForbidden());
        UUID id = create(clinicA);
        mvc.perform(json(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/patients/{id}",
                id), admin(clinicA), "{}")).andExpect(status().isForbidden());
    }
}
