package com.dev.api.auth.adapter;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class RfcTotpTest {

    /** Vecteurs de l'annexe B de la RFC 6238 (SHA1, secret "12345678901234567890"), sur 6 chiffres. */
    @Test
    void matches_the_rfc_test_vectors() {
        byte[] key = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

        assertThat(RfcTotp.code(key, 59 / 30)).isEqualTo("287082");
        assertThat(RfcTotp.code(key, 1111111109L / 30)).isEqualTo("081804");
        assertThat(RfcTotp.code(key, 1234567890L / 30)).isEqualTo("005924");
        assertThat(RfcTotp.code(key, 20000000000L / 30)).isEqualTo("353130");
    }

    @Test
    void accepts_one_step_of_clock_drift_and_nothing_more() {
        RfcTotp totp = new RfcTotp();
        String secret = totp.newSecret();
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        long step = now.getEpochSecond() / 30;
        byte[] key = RfcTotp.fromBase32(secret);

        assertThat(totp.matchingStep(secret, RfcTotp.code(key, step), now)).hasValue(step);
        assertThat(totp.matchingStep(secret, RfcTotp.code(key, step - 1), now)).hasValue(step - 1);
        assertThat(totp.matchingStep(secret, RfcTotp.code(key, step + 2), now)).isEmpty();
        assertThat(totp.matchingStep(secret, "abc", now)).isEmpty();
    }

    @Test
    void base32_round_trip() {
        byte[] bytes = {0, 1, 2, (byte) 0xff, 42, 7, 9};
        assertThat(RfcTotp.fromBase32(RfcTotp.base32(bytes))).isEqualTo(bytes);
        assertThat(RfcTotp.base32("12345678901234567890".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
    }
}
