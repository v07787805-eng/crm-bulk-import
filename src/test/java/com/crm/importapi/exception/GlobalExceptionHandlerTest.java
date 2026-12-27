
package com.crm.importapi.exception;

import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;

    @Mock
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        when(request.getRequestURI()).thenReturn("/api/imports");
    }

    @Test
    void shouldReturn400ForRequestValidationErrors() {

        BeanPropertyBindingResult bindingResult =
                new BeanPropertyBindingResult(new Object(), "request");

        bindingResult.addError(
                new FieldError(
                        "request",
                        "email",
                        "Invalid email address"
                )
        );

        MethodArgumentNotValidException exception =
                mock(MethodArgumentNotValidException.class);

        when(exception.getBindingResult()).thenReturn(bindingResult);

        ResponseEntity<ApiErrorResponse> response =
                handler.handleValidationException(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("Validation failed", response.getBody().message());
        assertEquals(
                "Invalid email address",
                response.getBody().fieldErrors().get("email")
        );
        assertEquals("/api/imports", response.getBody().path());
    }

    @Test
    void shouldReturn400ForConstraintViolations() {

        @SuppressWarnings("unchecked")
        ConstraintViolation<Object> violation =
                mock(ConstraintViolation.class);

        Path propertyPath = mock(Path.class);

        when(propertyPath.toString()).thenReturn("createImport.file");
        when(violation.getPropertyPath()).thenReturn(propertyPath);
        when(violation.getMessage()).thenReturn("File is required");

        ConstraintViolationException exception =
                new ConstraintViolationException(Set.of(violation));

        ResponseEntity<ApiErrorResponse> response =
                handler.handleConstraintViolation(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "File is required",
                response.getBody().fieldErrors().get("createImport.file")
        );
    }

    @Test
    void shouldReturn404ForEntityNotFound() {

        EntityNotFoundException exception =
                new EntityNotFoundException("Import job not found");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleNotFoundException(exception, request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("Import job not found", response.getBody().message());
    }

    @Test
    void shouldReturn409ForDuplicateRecords() {

        DataIntegrityViolationException exception =
                new DataIntegrityViolationException("Duplicate key");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleDuplicateException(exception, request);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "A record with the same unique values already exists",
                response.getBody().message()
        );
    }

    @Test
    void shouldReturn400ForMalformedJson() {

        HttpMessageNotReadableException exception =
                mock(HttpMessageNotReadableException.class);

        ResponseEntity<ApiErrorResponse> response =
                handler.handleInvalidJson(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "Invalid or malformed request body",
                response.getBody().message()
        );
    }

    @Test
    void shouldPreserveStatusFromResponseStatusException() {

        ResponseStatusException exception =
                new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid import request"
                );

        ResponseEntity<ApiErrorResponse> response =
                handler.handleResponseStatusException(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("Invalid import request", response.getBody().message());
    }

    @Test
    void shouldReturn400ForIllegalArgumentException() {

        IllegalArgumentException exception =
                new IllegalArgumentException("Invalid mapping configuration");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleBadRequest(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(
                "Invalid mapping configuration",
                response.getBody().message()
        );
    }

    @Test
    void shouldReturn500WithoutExposingInternalExceptionDetails() {

        Exception exception =
                new RuntimeException("Database password or internal details");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleGeneralException(exception, request);

        assertEquals(
                HttpStatus.INTERNAL_SERVER_ERROR,
                response.getStatusCode()
        );

        assertNotNull(response.getBody());

        assertEquals(
                "An unexpected server error occurred",
                response.getBody().message()
        );

        assertFalse(
                response.getBody().message().contains("Database password")
        );
    }

    @Test
    void shouldIncludeTimestampAndRequestPathInErrorResponse() {

        IllegalArgumentException exception =
                new IllegalArgumentException("Invalid input");

        ResponseEntity<ApiErrorResponse> response =
                handler.handleBadRequest(exception, request);

        assertNotNull(response.getBody());
        assertNotNull(response.getBody().timestamp());
        assertEquals("/api/imports", response.getBody().path());
        assertEquals(400, response.getBody().status());
        assertEquals("Bad Request", response.getBody().error());
    }
}
