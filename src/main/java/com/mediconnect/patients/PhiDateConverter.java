package com.mediconnect.patients;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Encrypts a LocalDate attribute (ISO-8601 text) at the JPA boundary. */
@Converter
@Component
class PhiDateConverter implements AttributeConverter<LocalDate, String> {

    private final PhiCipher cipher;

    PhiDateConverter(PhiCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(LocalDate attribute) {
        return attribute == null ? null : cipher.encrypt(attribute.toString());
    }

    @Override
    public LocalDate convertToEntityAttribute(String dbData) {
        return dbData == null ? null : LocalDate.parse(cipher.decrypt(dbData));
    }
}
