
package com.crm.importapi.controller;

import com.crm.importapi.dto.CancelImportRequest;
import com.crm.importapi.dto.CreateImportRequest;
import com.crm.importapi.dto.CreateImportResponse;
import com.crm.importapi.dto.ImportErrorResponse;
import com.crm.importapi.dto.ImportHistoryResponse;
import com.crm.importapi.dto.ImportJobDetailsResponse;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.security.CurrentUserService;
import com.crm.importapi.service.ImportService;

import org.springframework.http.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import jakarta.validation.Validator;

import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.ExampleObject;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportService importService;
    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final CurrentUserService currentUserService;

    public ImportController(
            ImportService importService,
            ObjectMapper objectMapper,
            Validator validator,
            CurrentUserService currentUserService
    ) {
        this.importService = importService;
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.currentUserService = currentUserService;
    }

    @Operation(
            summary = "Create a bulk import",
            description = "Uploads a CSV file and creates a bulk import job.",
            requestBody = @RequestBody(
                    required = true,
                    description = "CSV file and import configuration",
                    content = @io.swagger.v3.oas.annotations.media.Content(
                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE
                    )
            ),
            responses = {
                    @ApiResponse(
                            responseCode = "202",
                            description = "Import job successfully created",
                            content = @io.swagger.v3.oas.annotations.media.Content(
                                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                                    schema = @Schema(
                                            implementation = CreateImportResponse.class
                                    ),
                                    examples = @ExampleObject(
                                            value = """
                                                    {
                                                      "jobId": 1,
                                                      "status": "QUEUED",
                                                      "dryRun": false
                                                    }
                                                    """
                                    )
                            )
                    ),
                    @ApiResponse(
                            responseCode = "400",
                            description = "Invalid request or validation failure"
                    ),
                    @ApiResponse(
                            responseCode = "409",
                            description = "Idempotency key reused with a different request"
                    ),
                    @ApiResponse(
                            responseCode = "500",
                            description = "Internal server error"
                    )
            }
    )
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CreateImportResponse> createImport(

            @Parameter(
                    description = "CSV file to import",
                    required = true,
                    schema = @Schema(type = "string", format = "binary")
            )
            @RequestPart("file") MultipartFile file,

            @Parameter(
                    description = "Import configuration JSON",
                    required = true,
                    schema = @Schema(type = "string")
            )
            @RequestPart("request") String requestJson,

            @Parameter(
                    description = "Unique key used to prevent duplicate import creation",
                    example = "import-request-123"
            )
            @RequestHeader(
                    value = "Idempotency-Key",
                    required = false
            ) String idempotencyKey

    ) {

        CreateImportRequest request;

        try {
            request = objectMapper.readValue(
                    requestJson,
                    CreateImportRequest.class
            );
        } catch (JacksonException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid import request JSON"
            );
        }

        var violations = validator.validate(request);

        if (!violations.isEmpty()) {

            String errors = violations.stream()
                    .map(violation ->
                            violation.getPropertyPath()
                                    + ": "
                                    + violation.getMessage()
                    )
                    .collect(Collectors.joining(", "));

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    errors
            );
        }

        Long tenantId = currentUserService.getTenantId();
        Long userId = currentUserService.getUserId();

        CreateImportResponse response = importService.createImport(
                tenantId,
                userId,
                file,
                request.mappingId(),
                request.dryRun(),
                idempotencyKey
        );

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .body(response);
    }

    @Operation(
            summary = "Get import history",
            description = "Returns paginated import history with optional status and date filters."
    )
    @ApiResponse(
            responseCode = "200",
            description = "Import history retrieved successfully"
    )
    @GetMapping
    public ResponseEntity<Page<ImportHistoryResponse>> getImportHistory(

            @Parameter(
                    description = "Filter by import status",
                    example = "COMPLETED"
            )
            @RequestParam(required = false) ImportStatus status,

            @Parameter(
                    description = "Include imports created from this date",
                    example = "2026-12-01T00:00:00"
            )
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime fromDate,

            @Parameter(
                    description = "Include imports created until this date",
                    example = "2026-12-26T23:59:59"
            )
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime toDate,

            @RequestParam(defaultValue = "0") int page,

            @RequestParam(defaultValue = "20") int size

    ) {

        Long tenantId = currentUserService.getTenantId();

        Page<ImportHistoryResponse> response =
                importService.getImportHistory(
                        tenantId,
                        status,
                        fromDate,
                        toDate,
                        page,
                        size
                );

        return ResponseEntity.ok(response);
    }

    @Operation(
            summary = "Cancel an import job",
            description = "Cancels a queued or processing import job using partial-commit semantics."
    )
    @ApiResponse(responseCode = "200", description = "Import job cancelled or cancellation requested")
    @ApiResponse(responseCode = "404", description = "Import job not found")
    @ApiResponse(responseCode = "409", description = "Job is already COMPLETED or FAILED")
    @PostMapping("/{id}/cancel")
    public ResponseEntity<ImportJobDetailsResponse> cancelImportJob(
            @PathVariable("id") Long jobId,
            @jakarta.validation.Valid
            @org.springframework.web.bind.annotation.RequestBody(required = false)
            CancelImportRequest request
    ) {
        Long tenantId = currentUserService.getTenantId();
        Long userId = currentUserService.getUserId();
        String reason = request != null ? request.reason() : null;

        ImportJobDetailsResponse response =
                importService.cancelImport(tenantId, userId, jobId, reason);

        return ResponseEntity.ok(response);
    }

    @Operation(
            summary = "Get import job details",
            description = "Returns details and processing progress for a specific import job."
    )
    @ApiResponse(
            responseCode = "200",
            description = "Import job details retrieved successfully"
    )
    @ApiResponse(
            responseCode = "404",
            description = "Import job not found"
    )
    @GetMapping("/{id}")
    public ResponseEntity<ImportJobDetailsResponse> getImportJobDetails(

            @Parameter(
                    description = "Import job ID",
                    required = true,
                    example = "8"
            )
            @PathVariable("id") Long jobId

    ) {

        Long tenantId = currentUserService.getTenantId();

        ImportJobDetailsResponse response =
                importService.getImportJobDetails(
                        tenantId,
                        jobId
                );

        return ResponseEntity.ok(response);
    }

    @Operation(
            summary = "Get import validation errors",
            description = "Returns paginated validation errors for a specific import job."
    )
    @ApiResponse(
            responseCode = "200",
            description = "Import errors retrieved successfully"
    )
    @ApiResponse(
            responseCode = "404",
            description = "Import job not found"
    )
    @GetMapping("/{id}/errors")
    public ResponseEntity<Page<ImportErrorResponse>> getImportErrors(

            @Parameter(
                    description = "Import job ID",
                    required = true,
                    example = "8"
            )
            @PathVariable("id") Long jobId,

            @Parameter(
                    description = "Zero-based page number",
                    example = "0"
            )
            @RequestParam(defaultValue = "0") int page,

            @Parameter(
                    description = "Number of errors per page (maximum 100)",
                    example = "20"
            )
            @RequestParam(defaultValue = "20") int size

    ) {

        Long tenantId = currentUserService.getTenantId();

        Page<ImportErrorResponse> response =
                importService.getImportErrors(
                        tenantId,
                        jobId,
                        page,
                        size
                );

        return ResponseEntity.ok(response);
    }

    @Operation(
            summary = "Download import validation errors",
            description = "Downloads all validation errors for an import job as a streamed CSV file."
    )
    @ApiResponse(
            responseCode = "200",
            description = "CSV file downloaded successfully"
    )
    @ApiResponse(
            responseCode = "404",
            description = "Import job not found"
    )
    @GetMapping(
            value = "/{id}/errors.csv",
            produces = "text/csv"
    )
    public ResponseEntity<StreamingResponseBody> downloadImportErrorsCsv(

            @Parameter(
                    description = "Import job ID",
                    required = true,
                    example = "8"
            )
            @PathVariable("id") Long jobId

    ) {

        Long tenantId = currentUserService.getTenantId();

        // Verify tenant ownership before asynchronous streaming starts.
        importService.validateImportErrorsExport(tenantId, jobId);

        String fileName = "import-" + jobId + "-errors.csv";

        StreamingResponseBody responseBody = outputStream ->
                importService.writeImportErrorsCsv(jobId, outputStream);

        return ResponseEntity.ok()
                .contentType(new MediaType(
                        "text",
                        "csv",
                        StandardCharsets.UTF_8
                ))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(fileName)
                                .build()
                                .toString()
                )
                .body(responseBody);
    }
}
