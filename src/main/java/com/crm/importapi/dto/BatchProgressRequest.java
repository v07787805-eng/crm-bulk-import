
package com.crm.importapi.dto;

public record BatchProgressRequest(
        Long processedRecords,
        Long createdRecords,
        Long failedRecords,
        Long lastCommittedRecordNumber
) {
}
