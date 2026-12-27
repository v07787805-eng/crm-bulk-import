
package com.crm.importapi.dto;

public record RegisterResponse(
        Long userId,
        Long tenantId,
        String name,
        String email,
        String role,
        String message
) {}
