package com.mediconnect.patients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class PhiCipherTest {

    static final String KEY = Base64.getEncoder().encodeToString("synthetic-test-phi-key-32-bytes!".getBytes());

    final PhiCipher cipher = new PhiCipher(KEY);

    @Test
    void roundTripsAndNeverStoresPlaintext() {
        String stored = cipher.encrypt("Testy Synthetic");
        assertThat(stored).startsWith("v1:").doesNotContain("Testy");
        assertThat(cipher.decrypt(stored)).isEqualTo("Testy Synthetic");
    }

    @Test
    void usesAFreshIvForEveryValue() {
        assertThat(cipher.encrypt("same")).isNotEqualTo(cipher.encrypt("same"));
    }

    @Test
    void rejectsTamperedCiphertext() {
        String stored = cipher.encrypt("Testy Synthetic");
        int at = stored.length() - 6;
        char flipped = stored.charAt(at) == 'A' ? 'B' : 'A';
        String tampered = stored.substring(0, at) + flipped + stored.substring(at + 1);
        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAnotherKeyAndUnknownFormat() {
        String stored = cipher.encrypt("x");
        PhiCipher other = new PhiCipher(
                Base64.getEncoder().encodeToString("another-synthetic-key-32-bytes!!".getBytes()));
        assertThatThrownBy(() -> other.decrypt(stored)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt("plaintext")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesWeakOrMalformedKeys() {
        assertThatThrownBy(() -> new PhiCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PhiCipher("not base64 !!")).isInstanceOf(IllegalStateException.class);
    }
}
