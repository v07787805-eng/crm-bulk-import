
package com.crm.importapi.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

@Service
public class CurrentUserService {

    public Long getUserId() {
        return getClaimAsLong("userId");
    }

    public Long getTenantId() {
        return getClaimAsLong("tenantId");
    }

    public String getEmail() {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            throw new IllegalStateException(
                    "Authenticated JWT user not found"
            );
        }

        return jwtAuth.getToken().getClaimAsString("email");
    }

    private Long getClaimAsLong(String claimName) {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();

        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            throw new IllegalStateException(
                    "Authenticated JWT user not found"
            );
        }

        Object value = jwtAuth.getToken().getClaim(claimName);

        if (value instanceof Number number) {
            return number.longValue();
        }

        throw new IllegalStateException(
                "Missing or invalid JWT claim: " + claimName
        );
    }
}
