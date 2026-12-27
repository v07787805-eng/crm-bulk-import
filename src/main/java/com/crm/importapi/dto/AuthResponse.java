
package com.crm.importapi.dto;

public record AuthResponse(
        String accessToken,
        String tokenType,
        Long userId,
        Long tenantId,
        String name,
        String email,
        String role
) {}
