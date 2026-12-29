package com.crm.importapi.service;

import com.crm.importapi.dto.AuthResponse;
import com.crm.importapi.dto.LoginRequest;
import com.crm.importapi.dto.RegisterRequest;
import com.crm.importapi.dto.RegisterResponse;
import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.TenantRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Mock
    private TenantRepository tenantRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    // 1. Successful registration
    @Test
    void register_shouldCreateTenantAndUser() {

        when(passwordEncoder.encode("Password123!"))
                .thenReturn("encoded-password");

        when(tenantRepository.save(any(Tenant.class)))
                .thenAnswer(invocation -> {
                    Tenant tenant = invocation.getArgument(0);
                    ReflectionTestUtils.setField(tenant, "id", 10L);
                    return tenant;
                });

        when(appUserRepository.save(any(AppUser.class)))
                .thenAnswer(invocation -> {
                    AppUser user = invocation.getArgument(0);
                    ReflectionTestUtils.setField(user, "id", 20L);
                    return user;
                });

        RegisterRequest request = new RegisterRequest(
                " Alice ",
                " ALICE@Example.com ",
                "Password123!",
                " Acme "
        );

        RegisterResponse response = authService.register(request);

        assertNotNull(response);

        verify(tenantRepository).save(any(Tenant.class));

        verify(appUserRepository).save(argThat(user ->
                user.getName().equals("Alice")
                        && user.getEmail().equals("alice@example.com")
                        && user.getPasswordHash().equals("encoded-password")
                        && user.getRole().equals("USER")
                        && user.getTenant().getName().equals("Acme")
        ));

        verify(passwordEncoder).encode("Password123!");
    }

    // 2. Successful login
    @Test
    void login_shouldReturnAuthResponse() {

        AppUser user = createUser("encoded-password");

        when(appUserRepository.findByTenantIdAndEmail(
                10L, "alice@example.com"
        )).thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "Password123!", "encoded-password"
        )).thenReturn(true);

        when(jwtService.generateToken(
                20L, 10L, "alice@example.com", "USER"
        )).thenReturn("jwt-token");

        LoginRequest request = new LoginRequest(
                " ALICE@Example.com ",
                "Password123!",
                "10"
        );

        AuthResponse response = authService.login(request);

        assertNotNull(response);

        verify(jwtService).generateToken(
                20L, 10L, "alice@example.com", "USER"
        );
    }

    // 3. Invalid tenant ID
    @Test
    void login_shouldRejectInvalidTenantId() {

        LoginRequest request = new LoginRequest(
                "alice@example.com",
                "Password123!",
                "invalid"
        );

        assertThrows(
                BadCredentialsException.class,
                () -> authService.login(request)
        );

        verifyNoInteractions(appUserRepository);
        verifyNoInteractions(jwtService);
    }

    // 4. User does not exist
    @Test
    void login_shouldRejectUnknownUser() {

        when(appUserRepository.findByTenantIdAndEmail(
                10L, "alice@example.com"
        )).thenReturn(Optional.empty());

        LoginRequest request = new LoginRequest(
                "alice@example.com",
                "Password123!",
                "10"
        );

        assertThrows(
                BadCredentialsException.class,
                () -> authService.login(request)
        );

        verifyNoInteractions(passwordEncoder);
        verifyNoInteractions(jwtService);
    }

    // 5. Incorrect password
    @Test
    void login_shouldRejectIncorrectPassword() {

        AppUser user = createUser("encoded-password");

        when(appUserRepository.findByTenantIdAndEmail(
                10L, "alice@example.com"
        )).thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "WrongPassword!", "encoded-password"
        )).thenReturn(false);

        LoginRequest request = new LoginRequest(
                "alice@example.com",
                "WrongPassword!",
                "10"
        );

        assertThrows(
                BadCredentialsException.class,
                () -> authService.login(request)
        );

        verifyNoInteractions(jwtService);
    }

    // 6. Null password hash
    @Test
    void login_shouldRejectUserWithNullPasswordHash() {

        AppUser user = createUser(null);

        when(appUserRepository.findByTenantIdAndEmail(
                10L, "alice@example.com"
        )).thenReturn(Optional.of(user));

        LoginRequest request = new LoginRequest(
                "alice@example.com",
                "Password123!",
                "10"
        );

        assertThrows(
                BadCredentialsException.class,
                () -> authService.login(request)
        );

        verifyNoInteractions(jwtService);
        verifyNoInteractions(passwordEncoder);
    }

    private AppUser createUser(String passwordHash) {

        Tenant tenant = new Tenant();
        tenant.setName("Acme");
        ReflectionTestUtils.setField(tenant, "id", 10L);

        AppUser user = new AppUser();
        ReflectionTestUtils.setField(user, "id", 20L);

        user.setTenant(tenant);
        user.setName("Alice");
        user.setEmail("alice@example.com");
        user.setPasswordHash(passwordHash);
        user.setRole("USER");

        return user;
    }

}