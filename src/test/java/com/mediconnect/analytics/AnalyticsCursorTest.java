package com.mediconnect.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AnalyticsCursorTest {

    final AnalyticsCursor cursor = new AnalyticsCursor("synthetic-secret-0123456789abcdef");
    final UUID clinic = UUID.randomUUID();
    final LocalDate from = LocalDate.parse("2026-01-01");
    final LocalDate to = LocalDate.parse("2026-02-01");
    final LocalDate last = LocalDate.parse("2026-01-10");

    void assertInvalid(String value, UUID clinicId, LocalDate f, LocalDate t) {
        assertThatThrownBy(() -> cursor.decode(value, clinicId, f, t)).isInstanceOf(AnalyticsException.class)
                .hasMessageContaining("INVALID_CURSOR");
    }

    @Test
    void roundTripsForTheSameClinicAndRange() {
        assertThat(cursor.decode(cursor.encode(clinic, last, from, to), clinic, from, to)).isEqualTo(last);
    }

    @Test
    void isBoundToClinicAndRange() {
        String value = cursor.encode(clinic, last, from, to);
        assertInvalid(value, UUID.randomUUID(), from, to);
        assertInvalid(value, clinic, from.plusDays(1), to);
        assertInvalid(value, clinic, from, to.plusDays(1));
    }

    @Test
    void malformedTamperedForeignSecretAndOversizedCursorsAreRejected() {
        String value = cursor.encode(clinic, last, from, to);
        assertInvalid("", clinic, from, to);
        assertInvalid("nodot", clinic, from, to);
        assertInvalid(".abc", clinic, from, to);
        assertInvalid("%%%.%%%", clinic, from, to);
        assertInvalid(value.substring(0, value.length() - 2) + "AA", clinic, from, to);
        assertInvalid("x".repeat(250) + "." + "y", clinic, from, to);
        String other = new AnalyticsCursor("a-different-secret-0123456789abcdef").encode(clinic, last, from, to);
        assertInvalid(other, clinic, from, to);
    }
}
