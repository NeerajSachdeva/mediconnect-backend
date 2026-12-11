package com.mediconnect.patients;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Patient demographics (SPEC.md 5.1, minimal subset). Direct identifiers are encrypted at rest. The entity never
 * leaves the service layer: callers receive {@link PatientView}. Rows are soft-deleted via {@code deletedAt}.
 */
@Entity
@Table(name = "patient")
public class Patient {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Convert(converter = PhiStringConverter.class)
    @Column(name = "given_name", nullable = false, length = 1024)
    private String givenName;

    @Convert(converter = PhiStringConverter.class)
    @Column(name = "family_name", nullable = false, length = 1024)
    private String familyName;

    @Convert(converter = PhiDateConverter.class)
    @Column(name = "date_of_birth", nullable = false, length = 1024)
    private LocalDate dateOfBirth;

    @Convert(converter = PhiStringConverter.class)
    @Column(name = "phone_number", length = 1024)
    private String phoneNumber;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected Patient() {
    }

    Patient(UUID clinicId, PatientData data, Instant now) {
        this.clinicId = clinicId;
        this.createdAt = now;
        this.updatedAt = now;
        apply(data);
    }

    void update(PatientData data, Instant now) {
        apply(data);
        this.updatedAt = now;
    }

    void softDelete(Instant now) {
        this.deletedAt = now;
        this.updatedAt = now;
    }

    private void apply(PatientData data) {
        this.givenName = data.givenName();
        this.familyName = data.familyName();
        this.dateOfBirth = data.dateOfBirth();
        this.phoneNumber = data.phoneNumber();
    }

    public UUID getId() { return id; }
    public UUID getClinicId() { return clinicId; }
    public String getGivenName() { return givenName; }
    public String getFamilyName() { return familyName; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public String getPhoneNumber() { return phoneNumber; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public Long getVersion() { return version; }
}
