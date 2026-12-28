package com.crm.importapi.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExceptionCoverageTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private HttpServletRequest request(String uri) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getRequestURI()).thenReturn(uri);
        return req;
    }

    @SuppressWarnings("unused")
    private void dummyMethod(String arg) {
    }

    @Test
    void shouldHandleBadCredentialsAndInvalidImportFileException() {
        InvalidImportFileException fileEx = new InvalidImportFileException("Bad CSV");
        assertEquals("Bad CSV", fileEx.getMessage());

        ResponseEntity<ApiErrorResponse> response = handler.handleBadCredentials(
                new BadCredentialsException("bad"), request("/api/auth/login")
        );
        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("Invalid email or password", response.getBody().message());
    }

    @Test
    void shouldMergeDuplicateFieldErrorsInValidationAndConstraintHandlers() throws Exception {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "req");
        bindingResult.addError(new FieldError("req", "email", "first error"));
        bindingResult.addError(new FieldError("req", "email", "second error"));

        Method method = ExceptionCoverageTest.class.getDeclaredMethod("dummyMethod", String.class);
        MethodArgumentNotValidException validationEx =
                new MethodArgumentNotValidException(new MethodParameter(method, 0), bindingResult);

        ResponseEntity<ApiErrorResponse> valResp =
                handler.handleValidationException(validationEx, request("/api/auth/register"));
        assertEquals("first error", valResp.getBody().fieldErrors().get("email"));

        Path path = mock(Path.class);
        when(path.toString()).thenReturn("size");

        @SuppressWarnings("unchecked")
        ConstraintViolation<Object> v1 = mock(ConstraintViolation.class);
        when(v1.getPropertyPath()).thenReturn(path);
        when(v1.getMessage()).thenReturn("must be >= 1");

        @SuppressWarnings("unchecked")
        ConstraintViolation<Object> v2 = mock(ConstraintViolation.class);
        when(v2.getPropertyPath()).thenReturn(path);
        when(v2.getMessage()).thenReturn("duplicate size rule");

        Set<ConstraintViolation<?>> violations = new LinkedHashSet<>();
        violations.add(v1);
        violations.add(v2);

        ResponseEntity<ApiErrorResponse> cvResp = handler.handleConstraintViolation(
                new ConstraintViolationException(violations), request("/api/imports")
        );
        String sizeMsg = cvResp.getBody().fieldErrors().get("size");
        assertTrue("must be >= 1".equals(sizeMsg) || "duplicate size rule".equals(sizeMsg));
    }

    @Test
    void shouldFallbackToStatusReasonPhraseWhenResponseStatusExceptionReasonIsNull() {
        ResponseStatusException ex = new ResponseStatusException(HttpStatus.NOT_FOUND);
        ResponseEntity<ApiErrorResponse> resp =
                handler.handleResponseStatusException(ex, request("/api/imports/999"));

        assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
        assertEquals("Not Found", resp.getBody().message());
    }
}
