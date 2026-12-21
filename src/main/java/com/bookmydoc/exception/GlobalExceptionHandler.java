package com.bookmydoc.exception;

import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(InvalidAppointmentTimeException.class)
    public ResponseEntity<Object> handleInvalidAppointmentTime(
            InvalidAppointmentTimeException ex,
            WebRequest request
    ) {
        return handleProblem(ex, HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Object> handleResourceNotFound(
            ResourceNotFoundException ex,
            WebRequest request
    ) {
        return handleProblem(ex, HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler(BookingConflictException.class)
    public ResponseEntity<Object> handleBookingConflict(
            BookingConflictException ex,
            WebRequest request
    ) {
        return handleProblem(ex, HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) {
        // Preserve Spring ErrorResponse subclasses not already listed in ResponseEntityExceptionHandler.
        if (ex instanceof ErrorResponse errorResponse) {
            return handleExceptionInternal(
                    ex,
                    errorResponse.getBody(),
                    errorResponse.getHeaders(),
                    errorResponse.getStatusCode(),
                    request
            );
        }
        return handleExceptionInternal(ex, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex,
            Object body,
            HttpHeaders headers,
            HttpStatusCode statusCode,
            WebRequest request
    ) {
        if (statusCode.is5xxServerError()) {
            // Centralize 5xx logging and response sanitization (covers ErrorResponse, MVC 500s, and return validation).
            log.error("Server error while processing request (status={})", statusCode.value(), ex);
            ProblemDetail safeBody = createProblemDetail(
                    ex,
                    statusCode,
                    "An unexpected error occurred.",
                    null,
                    null,
                    request
            );
            return super.handleExceptionInternal(ex, safeBody, headers, statusCode, request);
        }
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        Map<String, String> errors = new LinkedHashMap<>();
        // Include field/object names and constraint messages only; never echo rejected input values.
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            appendError(errors, fieldError.getField(), fieldError.getDefaultMessage());
        }
        for (ObjectError globalError : ex.getBindingResult().getGlobalErrors()) {
            appendError(errors, globalError.getObjectName(), globalError.getDefaultMessage());
        }
        ProblemDetail body = createProblemDetail(ex, status, "Request validation failed.", null, null, request);
        body.setProperty("errors", errors);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        if (status.is5xxServerError()) {
            return handleExceptionInternal(ex, null, headers, status, request);
        }
        Map<String, String> errors = new LinkedHashMap<>();
        // Read parameter names and messages only; never expose rejected argument values.
        ex.getParameterValidationResults().forEach(result -> {
            String param = result.getMethodParameter().getParameterName();
            String key = (param != null) ? param : "parameter";
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                appendError(errors, key, error.getDefaultMessage());
            }
        });
        ProblemDetail body = createProblemDetail(ex, status, "Request validation failed.", null, null, request);
        body.setProperty("errors", errors);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request
    ) {
        // Override default Spring message so rejected raw values and target class names are not echoed.
        String param = ex.getPropertyName();
        String detail = (param != null)
                ? "Invalid value for parameter '" + param + "'."
                : "Invalid parameter value.";
        ProblemDetail body = createProblemDetail(ex, status, detail, null, null, request);
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    private ResponseEntity<Object> handleProblem(
            Exception ex,
            HttpStatus status,
            String detail,
            WebRequest request
    ) {
        ProblemDetail body = createProblemDetail(ex, status, detail, null, null, request);
        return handleExceptionInternal(ex, body, new HttpHeaders(), status, request);
    }

    private static void appendError(Map<String, String> errors, String key, String message) {
        String safeMessage = (message != null && !message.isBlank()) ? message : "Invalid value";
        errors.merge(key, safeMessage, (existing, added) -> existing + "; " + added);
    }
}
