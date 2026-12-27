
package com.crm.importapi.dto;

public record ImportJobClaim(
        Long jobId,
        Long tenantId,
        String storageKey,
        String mappingSnapshot,
        boolean dryRun,
        String workerId,
        String leaseToken
) {
}
