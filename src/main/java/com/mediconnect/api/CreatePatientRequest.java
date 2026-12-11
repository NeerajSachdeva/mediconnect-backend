package com.mediconnect.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Whitelisted create body. Clinic, id, timestamps and version are not accepted; unknown fields are rejected. */
public record CreatePatientRequest(
        @NotBlank @Size(max = 100) String givenName,
        @NotBlank @Size(max = 100) String familyName,
        @NotNull @Past LocalDate dateOfBirth,
        @Pattern(regexp = "^\\+[1-9][0-9]{6,14}$") String phoneNumber) {
}
