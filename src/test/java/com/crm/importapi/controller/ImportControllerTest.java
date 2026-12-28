
package com.crm.importapi.controller;

import com.crm.importapi.dto.CreateImportRequest;
import com.crm.importapi.dto.CreateImportResponse;
import com.crm.importapi.dto.ImportErrorResponse;
import com.crm.importapi.dto.ImportHistoryResponse;
import com.crm.importapi.dto.ImportJobDetailsResponse;
import com.crm.importapi.enums.ImportStatus;
import com.crm.importapi.service.ImportService;
import com.crm.importapi.security.CurrentUserService;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.Validator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Set;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportControllerTest {

    @Mock
    private ImportService importService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private Validator validator;

    @Mock
    private CurrentUserService currentUserService;

    @InjectMocks
    private ImportController importController;

    private CreateImportRequest importRequest;

    private MockMultipartFile file;

    private static final Long TENANT_ID = 4L;
    private static final Long USER_ID = 5L;
    private static final Long MAPPING_ID = 4L;
    private static final Long JOB_ID = 8L;

    @BeforeEach
    void setUp() {

        importRequest = new CreateImportRequest(4L, false);

        file = new MockMultipartFile(
                "file",
                "customers.csv",
                "text/csv",
                "external_ref,full_name,email\nC001,John,john@example.com"
                        .getBytes()
        );
    }

    // 1. Create import successfully

    @Test
    void shouldCreateImportSuccessfully() throws Exception {

        String requestJson = """
                {
                    "mappingId": 4,
                    "dryRun": false
                }
                """;

        CreateImportResponse expectedResponse =
                mock(CreateImportResponse.class);

        when(objectMapper.readValue(
                requestJson,
                CreateImportRequest.class
        )).thenReturn(importRequest);

        when(validator.validate(importRequest))
                .thenReturn(Set.of());

        when(currentUserService.getTenantId())
                .thenReturn(TENANT_ID);

        when(currentUserService.getUserId())
                .thenReturn(USER_ID);

        when(importService.createImport(
                TENANT_ID,
                USER_ID,
                file,
                MAPPING_ID,
                false,
                null
        )).thenReturn(expectedResponse);

        ResponseEntity<CreateImportResponse> response =
                importController.createImport(file, requestJson, null);

        assertEquals(HttpStatus.ACCEPTED, response.getStatusCode());
        assertSame(expectedResponse, response.getBody());

        verify(currentUserService).getTenantId();
        verify(currentUserService).getUserId();

        verify(importService).createImport(
                TENANT_ID,
                USER_ID,
                file,
                MAPPING_ID,
                false,
                null
        );
    }

    // 2. Reject invalid request JSON

    @Test
    void shouldRejectInvalidImportRequestJson() throws Exception {

        String invalidJson = "{ invalid json }";

        when(objectMapper.readValue(
                invalidJson,
                CreateImportRequest.class
        )).thenThrow(
                new tools.jackson.core.JacksonException("Invalid JSON") {}
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> importController.createImport(file, invalidJson, null)
        );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );

        verifyNoInteractions(importService);
    }

    // 3. Reject validation failures

    @Test
    void shouldRejectInvalidImportRequest() throws Exception {

        String requestJson = """
                {
                    "mappingId": null,
                    "dryRun": false
                }
                """;

        @SuppressWarnings("unchecked")
        ConstraintViolation<CreateImportRequest> violation =
                mock(ConstraintViolation.class);

        Path propertyPath = mock(Path.class);

        when(objectMapper.readValue(
                requestJson,
                CreateImportRequest.class
        )).thenReturn(importRequest);

        when(validator.validate(importRequest))
                .thenReturn(Set.of(violation));

        when(violation.getPropertyPath())
                .thenReturn(propertyPath);

        when(propertyPath.toString())
                .thenReturn("mappingId");

        when(violation.getMessage())
                .thenReturn("must not be null");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> importController.createImport(file, requestJson, null)
        );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );

        assertTrue(exception.getReason().contains("mappingId"));

        verifyNoInteractions(importService);
    }

    // 4. Get import history

    @Test
    void shouldReturnImportHistory() {

        Page<ImportHistoryResponse> expectedPage = Page.empty();

        when(currentUserService.getTenantId())
                .thenReturn(TENANT_ID);

        when(importService.getImportHistory(
                TENANT_ID,
                ImportStatus.COMPLETED,
                null,
                null,
                0,
                20
        )).thenReturn(expectedPage);

        ResponseEntity<Page<ImportHistoryResponse>> response =
                importController.getImportHistory(
                        ImportStatus.COMPLETED,
                        null,
                        null,
                        0,
                        20
                );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertSame(expectedPage, response.getBody());

        verify(currentUserService).getTenantId();

        verify(importService).getImportHistory(
                TENANT_ID,
                ImportStatus.COMPLETED,
                null,
                null,
                0,
                20
        );
    }

    // 5. Get import history with date filters

    @Test
    void shouldPassDateFiltersToImportService() {

        LocalDateTime fromDate =
                LocalDateTime.of(2026, 12, 1, 0, 0);

        LocalDateTime toDate =
                LocalDateTime.of(2026, 12, 26, 23, 59);

        when(currentUserService.getTenantId())
                .thenReturn(TENANT_ID);

        when(importService.getImportHistory(
                TENANT_ID,
                null,
                fromDate,
                toDate,
                1,
                10
        )).thenReturn(Page.empty());

        ResponseEntity<Page<ImportHistoryResponse>> response =
                importController.getImportHistory(
                        null,
                        fromDate,
                        toDate,
                        1,
                        10
                );

        assertEquals(HttpStatus.OK, response.getStatusCode());

        verify(currentUserService).getTenantId();

        verify(importService).getImportHistory(
                TENANT_ID,
                null,
                fromDate,
                toDate,
                1,
                10
        );
    }

    // 6. Get import job details

    @Test
    void shouldReturnImportJobDetails() {

        ImportJobDetailsResponse expectedResponse =
                mock(ImportJobDetailsResponse.class);

        when(currentUserService.getTenantId())
                .thenReturn(TENANT_ID);

        when(importService.getImportJobDetails(TENANT_ID, JOB_ID))
                .thenReturn(expectedResponse);

        ResponseEntity<ImportJobDetailsResponse> response =
                importController.getImportJobDetails(JOB_ID);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertSame(expectedResponse, response.getBody());

        verify(currentUserService).getTenantId();
        verify(importService).getImportJobDetails(TENANT_ID, JOB_ID);
    }

    // 7. Get paginated import errors

    @Test
    void shouldReturnPaginatedImportErrors() {

        Page<ImportErrorResponse> expectedPage = Page.empty();

        when(currentUserService.getTenantId())
                .thenReturn(TENANT_ID);

        when(importService.getImportErrors(
                TENANT_ID,
                JOB_ID,
                0,
                20
        )).thenReturn(expectedPage);

        ResponseEntity<Page<ImportErrorResponse>> response =
                importController.getImportErrors(
                        JOB_ID,
                        0,
                        20
                );

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertSame(expectedPage, response.getBody());

        verify(currentUserService).getTenantId();

        verify(importService).getImportErrors(
                TENANT_ID,
                JOB_ID,
                0,
                20
        );
    }

    // 8. Download validation errors as CSV

    @Test
    void shouldDownloadImportErrorsAsCsv() throws IOException {

        when(currentUserService.getTenantId())
                .thenReturn(TENANT_ID);

        ResponseEntity<StreamingResponseBody> response =
                importController.downloadImportErrorsCsv(JOB_ID);

        assertEquals(HttpStatus.OK, response.getStatusCode());

        assertEquals(
                "text/csv;charset=UTF-8",
                response.getHeaders().getContentType().toString()
        );

        assertTrue(
                response.getHeaders()
                        .getFirst("Content-Disposition")
                        .contains("import-8-errors.csv")
        );

        verify(currentUserService).getTenantId();

        verify(importService).validateImportErrorsExport(
                TENANT_ID,
                JOB_ID
        );

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        response.getBody().writeTo(outputStream);

        verify(importService).writeImportErrorsCsv(
                eq(JOB_ID),
                any()
        );
    }

    @Test
    void shouldCancelImportJobWithAndWithoutRequestBody() {
        when(currentUserService.getTenantId()).thenReturn(TENANT_ID);
        when(currentUserService.getUserId()).thenReturn(USER_ID);

        ImportJobDetailsResponse details = new ImportJobDetailsResponse(
                JOB_ID, "file.csv", ImportStatus.CANCELLED, true, false,
                10L, 5L, 5L, 0L, 5L, null, 1,
                LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.now(), USER_ID, "Stop"
        );
        when(importService.cancelImport(TENANT_ID, USER_ID, JOB_ID, "Stop")).thenReturn(details);
        when(importService.cancelImport(TENANT_ID, USER_ID, JOB_ID, null)).thenReturn(details);

        ResponseEntity<ImportJobDetailsResponse> withReason = importController.cancelImportJob(
                JOB_ID, new com.crm.importapi.dto.CancelImportRequest("Stop")
        );
        ResponseEntity<ImportJobDetailsResponse> withoutReason = importController.cancelImportJob(
                JOB_ID, null
        );

        assertEquals(HttpStatus.OK, withReason.getStatusCode());
        assertEquals(HttpStatus.OK, withoutReason.getStatusCode());
        verify(importService).cancelImport(TENANT_ID, USER_ID, JOB_ID, "Stop");
        verify(importService).cancelImport(TENANT_ID, USER_ID, JOB_ID, null);
    }
}
