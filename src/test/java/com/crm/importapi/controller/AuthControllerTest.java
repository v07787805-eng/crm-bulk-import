package com.crm.importapi.controller;

import com.crm.importapi.dto.AuthResponse;
import com.crm.importapi.dto.LoginRequest;
import com.crm.importapi.dto.RegisterRequest;
import com.crm.importapi.dto.RegisterResponse;
import com.crm.importapi.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthControllerTest {

    @Test
    void shouldRegisterAndLoginViaAuthService() {
        AuthService authService = mock(AuthService.class);
        AuthController controller = new AuthController(authService);

        RegisterRequest regReq = new RegisterRequest("Acme", "Alice", "a@acme.com", "secret123");
        RegisterResponse regResp = new RegisterResponse(1L, 10L, "Alice", "a@acme.com", "ADMIN", "Registered");
        when(authService.register(regReq)).thenReturn(regResp);

        ResponseEntity<RegisterResponse> registerResult = controller.register(regReq);
        assertEquals(HttpStatus.CREATED, registerResult.getStatusCode());
        assertSame(regResp, registerResult.getBody());
        verify(authService).register(regReq);

        LoginRequest loginReq = new LoginRequest("a@acme.com", "secret123", "10");
        AuthResponse authResp = new AuthResponse("jwt-token", "Bearer", 1L, 10L, "Alice", "a@acme.com", "ADMIN");
        when(authService.login(loginReq)).thenReturn(authResp);

        ResponseEntity<AuthResponse> loginResult = controller.login(loginReq);
        assertEquals(HttpStatus.OK, loginResult.getStatusCode());
        assertSame(authResp, loginResult.getBody());
        verify(authService).login(loginReq);
    }
}
