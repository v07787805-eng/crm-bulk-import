package com.crm.importapi.config;

import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtConfigTest {

    private final JwtConfig config = new JwtConfig();

    @Test
    void shouldRejectSecretShorterThan32Bytes() {
        assertThrows(IllegalArgumentException.class, () -> config.jwtSecretKey("too-short"));
    }

    @Test
    void shouldCreateHmacSecretKeyForValidSecret() {
        SecretKey key = config.jwtSecretKey("01234567890123456789012345678901");
        assertEquals("HmacSHA256", key.getAlgorithm());
    }
}
