package com.machinaguard.common.error;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.validation.ConstraintViolationException;

/**
 * Translates exceptions into RFC-7807 {@code application/problem+json}.
 *
 * <p>Written in Phase 4 rather than retrofitted later: once sixty endpoints
 * exist, adding consistent error handling is a far larger change than doing it
 * once at the start.
 *
 * <p>Unexpected exceptions are logged with their stack trace but never expose
 * it to the client -- a stack trace in a response body leaks class names,
 * library versions and occasionally query fragments.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final URI PROBLEM_BASE = URI.create("https://machinaguard.dev/problems/");

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail onBusiness(BusinessException ex) {
        return problem(ex.getStatus(), ex.getCode(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail onValidation(MethodArgumentNotValidException ex) {
        ProblemDetail detail =
                problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed");
        Map<String, String> fields = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fields.put(error.getField(), error.getDefaultMessage());
        }
        detail.setProperty("fields", fields);
        return detail;
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail onConstraintViolation(ConstraintViolationException ex) {
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail onTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "INVALID_PARAMETER",
                "Parameter '%s' has an invalid value".formatted(ex.getName()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail onUnreadableBody(HttpMessageNotReadableException ex) {
        return problem(HttpStatus.BAD_REQUEST, "MALFORMED_BODY", "Request body could not be parsed");
    }

    /**
     * Method security denials.
     *
     * <p>Without this handler the catch-all below turns every {@code
     * @PreAuthorize} rejection into a 500. The denial is thrown from inside the
     * service call, so this advice sees it before Spring Security's
     * {@code ExceptionTranslationFilter} ever gets the chance -- the filter only
     * handles what propagates out of the dispatcher. A technician attempting a
     * manager-only action would get "an unexpected error occurred" instead of a
     * clear 403, and the server log would fill with stack traces for what is
     * really just normal authorisation working as intended.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail onAccessDenied(AccessDeniedException ex) {
        return problem(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Your role does not permit this action");
    }

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail onAuthentication(AuthenticationException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail onUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return problem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "An unexpected error occurred. The incident has been logged.");
    }

    private ProblemDetail problem(HttpStatus status, String code, String message) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
        detail.setType(PROBLEM_BASE.resolve(code.toLowerCase().replace('_', '-')));
        detail.setTitle(status.getReasonPhrase());
        detail.setProperty("code", code);
        detail.setProperty("timestamp", Instant.now().toString());
        return detail;
    }
}
