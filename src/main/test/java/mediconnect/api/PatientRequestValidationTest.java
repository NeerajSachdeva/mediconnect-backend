package com.mediconnect.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.mediconnect.patients.PatientData;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PatientRequestValidationTest {

    static final LocalDate DOB = LocalDate.of(1990, 1, 2);

    final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    CreatePatientRequest create(String given, String family, LocalDate dob, String phone) {
        return new CreatePatientRequest(given, family, dob, phone);
    }

    @Test
    void acceptsAValidRequestWithAndWithoutPhone() {
        assertThat(validator.validate(create("Testy", "Synthetic", DOB, "+15550000001"))).isEmpty();
        assertThat(validator.validate(create("Testy", "Synthetic", DOB, null))).isEmpty();
    }

    @Test
    void rejectsBlankOversizedFutureMissingAndMalformedValues() {
        assertThat(validator.validate(create(" ", "Synthetic", DOB, null))).hasSize(1);
        assertThat(validator.validate(create("x".repeat(101), "Synthetic", DOB, null))).hasSize(1);
        assertThat(validator.validate(create("Testy", "Synthetic", LocalDate.now().plusDays(1), null))).hasSize(1);
        assertThat(validator.validate(create("Testy", "Synthetic", null, null))).hasSize(1);
        assertThat(validator.validate(create("Testy", "Synthetic", DOB, "555-0001"))).hasSize(1);
    }

    @Test
    void updateRequiresANonNegativeVersion() {
        assertThat(validator.validate(new UpdatePatientRequest("Testy", "Synthetic", DOB, null, 0L))).isEmpty();
        assertThat(validator.validate(new UpdatePatientRequest("Testy", "Synthetic", DOB, null, null))).hasSize(1);
        assertThat(validator.validate(new UpdatePatientRequest("Testy", "Synthetic", DOB, null, -1L))).hasSize(1);
    }

    @Test
    void mapperTrimsNames() {
        PatientData data = PatientMapper.toData(create("  Testy ", " Synthetic", DOB, null));
        assertThat(data.givenName()).isEqualTo("Testy");
        assertThat(data.familyName()).isEqualTo("Synthetic");
    }
}
