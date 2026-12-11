package com.mediconnect.api;

import com.mediconnect.patients.PatientData;
import com.mediconnect.patients.PatientView;

/** The only place that converts between API DTOs and the service model. */
final class PatientMapper {

    private PatientMapper() {
    }

    static PatientData toData(CreatePatientRequest request) {
        return new PatientData(request.givenName().strip(), request.familyName().strip(), request.dateOfBirth(),
                request.phoneNumber());
    }

    static PatientData toData(UpdatePatientRequest request) {
        return new PatientData(request.givenName().strip(), request.familyName().strip(), request.dateOfBirth(),
                request.phoneNumber());
    }

    static PatientResponse toResponse(PatientView view) {
        return new PatientResponse(view.id(), view.givenName(), view.familyName(), view.dateOfBirth(),
                view.phoneNumber(), view.createdAt(), view.updatedAt(), view.version());
    }
}
