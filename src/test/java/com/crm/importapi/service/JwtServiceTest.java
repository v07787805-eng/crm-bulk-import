package com.crm.importapi.service;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtServiceTest {

    @Test
    void shouldGenerateAndDecodeToken() {
        JwtEncoder encoder = mock(JwtEncoder.class);
        JwtDecoder decoder = mock(JwtDecoder.class);
        JwtService jwtService = new JwtService(encoder, decoder, 3600000L);

        Jwt encodedJwt = new Jwt(
                "signed-token",
                Instant.now(),
                Instant.now().plusSeconds(3600),
                Map.of("alg", "HS256"),
                Map.of("sub", "10")
        );
        when(encoder.encode(any(JwtEncoderParameters.class))).thenReturn(encodedJwt);
        when(decoder.decode("signed-token")).thenReturn(encodedJwt);

        String token = jwtService.generateToken(10L, 59L, "user@example.com", "ADMIN");
        Jwt decoded = jwtService.decodeToken(token);

        assertEquals("signed-token", token);
        assertSame(encodedJwt, decoded);
        verify(encoder).encode(any(JwtEncoderParameters.class));
        verify(decoder).decode("signed-token");
    }
}
