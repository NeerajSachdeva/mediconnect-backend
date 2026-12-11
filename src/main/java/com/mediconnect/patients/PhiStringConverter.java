package com.mediconnect.patients;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/** Encrypts a String attribute at the JPA boundary. */
@Converter
@Component
class PhiStringConverter implements AttributeConverter<String, String> {

    private final PhiCipher cipher;

    PhiStringConverter(PhiCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return attribute == null ? null : cipher.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return dbData == null ? null : cipher.decrypt(dbData);
    }
}
