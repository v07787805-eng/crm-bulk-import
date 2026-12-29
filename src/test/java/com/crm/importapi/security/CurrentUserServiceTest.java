
package com.crm.importapi.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CurrentUserServiceTest {

    private CurrentUserService currentUserService;

    @BeforeEach
    void setUp() {
        currentUserService = new CurrentUserService();
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getUserIdShouldReturnLongClaim() {
        setJwtAuthentication(Map.of(
                "userId", 60,
                "tenantId", 59,
                "email", "test@example.com"
        ));

        assertEquals(60L, currentUserService.getUserId());
    }

    @Test
    void getTenantIdShouldReturnLongClaim() {
        setJwtAuthentication(Map.of(
                "userId", 60L,
                "tenantId", 59L,
                "email", "test@example.com"
        ));

        assertEquals(59L, currentUserService.getTenantId());
    }

    @Test
    void getUserIdShouldConvertDifferentNumberTypesToLong() {
        setJwtAuthentication(Map.of(
                "userId", 60.0,
                "tenantId", 59,
                "email", "test@example.com"
        ));

        assertEquals(60L, currentUserService.getUserId());
    }

    @Test
    void getEmailShouldReturnEmailClaim() {
        setJwtAuthentication(Map.of(
                "userId", 60,
                "tenantId", 59,
                "email", "test@example.com"
        ));

        assertEquals("test@example.com", currentUserService.getEmail());
    }

    @Test
    void getEmailShouldReturnNullWhenEmailClaimIsMissing() {
        setJwtAuthentication(Map.of(
                "userId", 60,
                "tenantId", 59
        ));

        assertNull(currentUserService.getEmail());
    }

    @Test
    void getUserIdShouldRejectMissingClaim() {
        setJwtAuthentication(Map.of(
                "tenantId", 59,
                "email", "test@example.com"
        ));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> currentUserService.getUserId()
        );

        assertEquals(
                "Missing or invalid JWT claim: userId",
                exception.getMessage()
        );
    }

    @Test
    void getTenantIdShouldRejectInvalidClaimType() {
        setJwtAuthentication(Map.of(
                "userId", 60,
                "tenantId", "59",
                "email", "test@example.com"
        ));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> currentUserService.getTenantId()
        );

        assertEquals(
                "Missing or invalid JWT claim: tenantId",
                exception.getMessage()
        );
    }

    @Test
    void getUserIdShouldRejectNonJwtAuthentication() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("user", "password")
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> currentUserService.getUserId()
        );

        assertEquals("Authenticated JWT user not found", exception.getMessage());
    }

    @Test
    void getTenantIdShouldRejectMissingAuthentication() {
        SecurityContextHolder.clearContext();

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> currentUserService.getTenantId()
        );

        assertEquals("Authenticated JWT user not found", exception.getMessage());
    }

    @Test
    void getEmailShouldRejectNonJwtAuthentication() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("user", "password")
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> currentUserService.getEmail()
        );

        assertEquals("Authenticated JWT user not found", exception.getMessage());
    }

    private void setJwtAuthentication(Map<String, Object> claims) {
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .claims(existingClaims -> existingClaims.putAll(claims))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(jwt);

        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
