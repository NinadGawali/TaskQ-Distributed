package com.taskq.scheduler.exception;

import com.taskq.common.dto.response.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;

import static com.taskq.scheduler.monitoring.CorrelationIdFilter.MDC_KEY;

/**
 * Single place every controller's exceptions funnel through — controllers never build error
 * responses themselves (docs/02-low-level-design.md, layering rules).
 *
 * <p>Extends {@link ResponseEntityExceptionHandler} so that every Spring MVC framework
 * exception (unmapped route, wrong HTTP verb, unsupported media type, unreadable body, ...)
 * keeps the status code Spring already determined for it. Handling those one-by-one is
 * whack-a-mole: each is a separate class and several (e.g. {@code NoResourceFoundException},
 * {@code HttpRequestMethodNotSupportedException}) do NOT share a common exception supertype,
 * so any that were missed would fall through to the catch-all and be reported as a wrong 500.
 * {@link #handleExceptionInternal} re-renders them all into this API's standard error envelope
 * (docs/04-api-contracts.md).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // --- Domain exceptions -------------------------------------------------------------

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(InvalidJobStateException.class)
    public ResponseEntity<ErrorResponse> handleInvalidState(InvalidJobStateException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "INVALID_STATE", ex.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage(), request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception processing {} {}", request.getMethod(), request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred",
                request.getRequestURI());
    }

    // --- Spring MVC framework exceptions -----------------------------------------------

    /** Surfaces the first field error so the client is told exactly which field is invalid. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getField() + " " + fe.getDefaultMessage())
                .orElse("Validation failed");
        return new ResponseEntity<>(
                body(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message, path(request)),
                HttpStatus.BAD_REQUEST);
    }

    /** Re-renders every framework exception into this API's standard error envelope. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        String error = status.is4xxClientError() ? "CLIENT_ERROR" : "SERVER_ERROR";
        return new ResponseEntity<>(body(status, error, ex.getMessage(), path(request)), status);
    }

    // --- Helpers -----------------------------------------------------------------------

    private String path(WebRequest request) {
        return request instanceof ServletWebRequest servletRequest
                ? servletRequest.getRequest().getRequestURI()
                : request.getDescription(false);
    }

    private ErrorResponse body(HttpStatus status, String error, String message, String path) {
        return new ErrorResponse(Instant.now(), status.value(), error, message, MDC.get(MDC_KEY), path);
    }

    private ResponseEntity<ErrorResponse> build(HttpStatus status, String error, String message, String path) {
        return ResponseEntity.status(status).body(body(status, error, message, path));
    }
}
