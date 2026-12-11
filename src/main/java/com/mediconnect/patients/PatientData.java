package com.mediconnect.patients;

import java.time.LocalDate;

/** Writable patient fields (a whitelist; id, clinic, timestamps and version are never client-supplied). */
public record PatientData(String givenName, String familyName, LocalDate dateOfBirth, String phoneNumber) {
}
