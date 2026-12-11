package com.mediconnect.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Full replacement of the writable fields. {@code version} is the version last read, for stale-write detection. */
public record UpdatePatientRequest(
        @NotBlank @Size(max = 100) String givenName,
        @NotBlank @Size(max = 100) String familyName,
        @NotNull @Past LocalDate dateOfBirth,
        @Pattern(regexp = "^\\+[1-9][0-9]{6,14}$") String phoneNumber,
        @NotNull @PositiveOrZero Long version) {
}
