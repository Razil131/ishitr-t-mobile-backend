package ru.tmobile.backend.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;

import ru.tmobile.backend.auth.dto.RequestCodeRequest;
import ru.tmobile.backend.clock.service.VirtualClockService;
import ru.tmobile.backend.shared.dto.ErrorResponse;
import ru.tmobile.backend.shared.trace.TraceContext;

class GlobalExceptionHandlerTest {
    GlobalExceptionHandler handler;

    @BeforeEach void up() { handler = new GlobalExceptionHandler(new VirtualClockService()); }

    @Test void handlesBusinessRuleWithStatusAndCode() {
        BusinessRuleViolationException ex = new BusinessRuleViolationException(
            "INVALID_CODE", "bad code", HttpStatus.BAD_REQUEST);
        ResponseEntity<ErrorResponse> r = handler.handleBusinessRule(ex);
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertNotNull(r.getBody());
        assertEquals("INVALID_CODE", r.getBody().error_code());
        assertEquals("bad code", r.getBody().message());
        assertNull(r.getBody().details());
        assertNotNull(r.getBody().timestamp());
        assertNotNull(r.getBody().trace_id());
    }

    @Test void handlesBusinessRuleWithRetryAfterHeader() {
        BusinessRuleViolationException ex = new BusinessRuleViolationException(
            "MAX_ATTEMPTS_EXCEEDED", "blocked", HttpStatus.TOO_MANY_REQUESTS, 300);
        ResponseEntity<ErrorResponse> r = handler.handleBusinessRule(ex);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, r.getStatusCode());
        assertEquals("300", r.getHeaders().getFirst("Retry-After"));
        assertEquals("MAX_ATTEMPTS_EXCEEDED", r.getBody().error_code());
    }

    @Test void handlesBusinessRuleWithConflictStatus() {
        BusinessRuleViolationException ex = new BusinessRuleViolationException(
            "BR_01", "already in group", HttpStatus.CONFLICT);
        ResponseEntity<ErrorResponse> r = handler.handleBusinessRule(ex);
        assertEquals(HttpStatus.CONFLICT, r.getStatusCode());
        assertNull(r.getHeaders().getFirst("Retry-After"));
    }

    @Test void handleAuthenticationReturns401() {
        AuthenticationException ex = new AuthenticationException(
            "UNAUTHORIZED", "Invalid or missing JWT token");

        ResponseEntity<ErrorResponse> response = handler.handleAuthentication(ex);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("UNAUTHORIZED", response.getBody().error_code());
        assertEquals("Invalid or missing JWT token", response.getBody().message());
    }

    @Test void handleAuthorizationReturns403() {
        AuthorizationException ex = new AuthorizationException(
            "FORBIDDEN", "Only group owner can perform this action");

        ResponseEntity<ErrorResponse> response = handler.handleAuthorization(ex);

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("FORBIDDEN", response.getBody().error_code());
        assertEquals("Only group owner can perform this action", response.getBody().message());
    }

    @Test void handlesValidationErrorsAggregatingFieldMessages() {
        RequestCodeRequest target = new RequestCodeRequest("");
        BeanPropertyBindingResult br = new BeanPropertyBindingResult(target, "request");
        br.addError(new FieldError("request", "phone_number", "must not be blank"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, br);

        ResponseEntity<ErrorResponse> r = handler.handleValidation(ex);
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("VALIDATION_ERROR", r.getBody().error_code());
        assertEquals("must not be blank", r.getBody().details().get("phone_number"));
    }

    @Test void validationHandlerDoesNotFailWithEmptyErrors() {
        RequestCodeRequest target = new RequestCodeRequest("");
        BeanPropertyBindingResult br = new BeanPropertyBindingResult(target, "request");
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, br);
        ResponseEntity<ErrorResponse> r = handler.handleValidation(ex);
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertTrue(r.getBody().details().isEmpty());
    }

    @Test void handlesIllegalArgumentAsBadRequest() {
        ResponseEntity<ErrorResponse> r = handler.handleIllegalArgument(new IllegalArgumentException("bad"));
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("INVALID_ARGUMENT", r.getBody().error_code());
        assertEquals("bad", r.getBody().message());
    }

    @Test void reusesCurrentTraceIdInErrorResponse() {
        TraceContext.setTraceId("trace-handler-1");
        try {
            ResponseEntity<ErrorResponse> r = handler.handleIllegalArgument(
                new IllegalArgumentException("bad"));
            assertEquals("trace-handler-1", r.getBody().trace_id());
        } finally {
            TraceContext.clear();
        }
    }
}
