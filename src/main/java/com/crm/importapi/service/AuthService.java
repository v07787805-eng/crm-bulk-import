
package com.crm.importapi.service;

import com.crm.importapi.dto.AuthResponse;
import com.crm.importapi.dto.LoginRequest;
import com.crm.importapi.dto.RegisterRequest;
import com.crm.importapi.dto.RegisterResponse;
import com.crm.importapi.entity.AppUser;
import com.crm.importapi.entity.Tenant;
import com.crm.importapi.repository.AppUserRepository;
import com.crm.importapi.repository.TenantRepository;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final AppUserRepository appUserRepository;
    private final TenantRepository tenantRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            AppUserRepository appUserRepository,
            TenantRepository tenantRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.appUserRepository = appUserRepository;
        this.tenantRepository = tenantRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {

        String name = request.name().trim();
        String email = request.email().trim().toLowerCase();
        String tenantName = request.tenantName().trim();

        // Create a new tenant.
        Tenant tenant = new Tenant();
        tenant.setName(tenantName);

        tenant = tenantRepository.save(tenant);

        // Create the first user belonging to this tenant.
        AppUser user = new AppUser();

        user.setTenant(tenant);
        user.setName(name);
        user.setEmail(email);

        // Never store the raw password.
        user.setPasswordHash(
                passwordEncoder.encode(request.password())
        );

        user.setRole("USER");

        user = appUserRepository.save(user);

        return new RegisterResponse(
                user.getId(),
                tenant.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                "Registration successful"
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {

        Long tenantId;

        try {
            tenantId = Long.parseLong(request.tenantId());
        } catch (NumberFormatException exception) {
            throw new BadCredentialsException("Invalid email or password");
        }

        AppUser user = appUserRepository
                .findByTenantIdAndEmail(
                        tenantId,
                        request.email().trim().toLowerCase()
                )
                .orElseThrow(() ->
                        new BadCredentialsException(
                                "Invalid email or password"
                        )
                );
        System.out.println("User found: " + user.getEmail());
        System.out.println("Hash exists: " + (user.getPasswordHash() != null));
        System.out.println("Password matches: " +
                passwordEncoder.matches(
                        request.password(),
                        user.getPasswordHash()
                ));
        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(
                request.password(),
                user.getPasswordHash()
        )) {

            throw new BadCredentialsException(
                    "Invalid email or password"
            );
        }

        String token = jwtService.generateToken(
                user.getId(),
                user.getTenant().getId(),
                user.getEmail(),
                user.getRole()
        );

        return new AuthResponse(
                token,
                "Bearer",
                user.getId(),
                user.getTenant().getId(),
                user.getName(),
                user.getEmail(),
                user.getRole()
        );
    }
}
