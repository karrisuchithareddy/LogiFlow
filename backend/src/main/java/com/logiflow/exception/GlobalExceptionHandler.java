package com.logiflow.exception;

import com.logiflow.dto.ApiErrorResponse;
import com.logiflow.dto.FieldValidationError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final Clock clock;

    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(
        MethodArgumentNotValidException ex,
        HttpServletRequest request
    ) {
        List<FieldValidationError> fieldErrors = ex.getBindingResult()
            .getFieldErrors()
            .stream()
            .map(err -> new FieldValidationError(err.getField(), err.getDefaultMessage()))
            .toList();

        return buildResponse(
            HttpStatus.BAD_REQUEST,
            "Request validation failed.",
            request.getRequestURI(),
            fieldErrors
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
        ConstraintViolationException ex,
        HttpServletRequest request
    ) {
        List<FieldValidationError> fieldErrors = ex.getConstraintViolations()
            .stream()
            .map(violation -> new FieldValidationError(
                violation.getPropertyPath().toString(),
                violation.getMessage()
            ))
            .toList();

        return buildResponse(
            HttpStatus.BAD_REQUEST,
            "Request constraint validation failed.",
            request.getRequestURI(),
            fieldErrors
        );
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MissingServletRequestPartException.class,
        MethodArgumentTypeMismatchException.class,
        MultipartException.class,
        InvalidFileUploadException.class,
        CsvParsingException.class,
        InvalidQueryFilterException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequest(
        Exception ex,
        HttpServletRequest request
    ) {
        String message = switch (ex) {
            case InvalidFileUploadException invalid -> invalid.getMessage();
            case CsvParsingException csvError -> csvError.getMessage();
            case InvalidQueryFilterException filterError -> filterError.getMessage();
            case MethodArgumentTypeMismatchException mismatch ->
                "Invalid value for parameter '" + mismatch.getName() + "'.";
            case MissingServletRequestPartException missingPart ->
                "Required file part '" + missingPart.getRequestPartName() + "' is missing.";
            case MultipartException ignored -> "Invalid multipart file upload request.";
            default -> "Malformed or invalid request payload.";
        };
        return buildResponse(
            HttpStatus.BAD_REQUEST,
            message,
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler({
        MaxUploadSizeExceededException.class,
        FileTooLargeException.class
    })
    public ResponseEntity<ApiErrorResponse> handlePayloadTooLarge(
        Exception ex,
        HttpServletRequest request
    ) {
        return buildResponse(
            HttpStatus.PAYLOAD_TOO_LARGE,
            "Uploaded file exceeds the maximum allowed size.",
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler(FileStorageException.class)
    public ResponseEntity<ApiErrorResponse> handleFileStorageException(
        FileStorageException ex,
        HttpServletRequest request
    ) {
        log.error("File storage failure on path={}", request.getRequestURI(), ex);
        return buildResponse(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "Failed to store uploaded file.",
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiErrorResponse> handleAuthenticationException(
        AuthenticationException ex,
        HttpServletRequest request
    ) {
        return buildResponse(
            HttpStatus.UNAUTHORIZED,
            "Invalid credentials or inactive user account.",
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(
        AccessDeniedException ex,
        HttpServletRequest request
    ) {
        return buildResponse(
            HttpStatus.FORBIDDEN,
            "You do not have permission to access this resource.",
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(
        ResourceNotFoundException ex,
        HttpServletRequest request
    ) {
        return buildResponse(
            HttpStatus.NOT_FOUND,
            ex.getMessage(),
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler({DuplicateResourceException.class, InvalidUploadStateException.class})
    public ResponseEntity<ApiErrorResponse> handleConflict(
        RuntimeException ex,
        HttpServletRequest request
    ) {
        return buildResponse(
            HttpStatus.CONFLICT,
            ex.getMessage(),
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResourceFound(
        NoResourceFoundException ex,
        HttpServletRequest request
    ) {
        return buildResponse(
            HttpStatus.NOT_FOUND,
            "Requested endpoint or resource was not found.",
            request.getRequestURI(),
            List.of()
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpectedException(
        Exception ex,
        HttpServletRequest request
    ) {
        log.error("Unhandled exception on path={}", request.getRequestURI(), ex);
        return buildResponse(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "An unexpected internal error occurred.",
            request.getRequestURI(),
            List.of()
        );
    }

    private ResponseEntity<ApiErrorResponse> buildResponse(
        HttpStatus status,
        String message,
        String path,
        List<FieldValidationError> fieldErrors
    ) {
        ApiErrorResponse body = new ApiErrorResponse(
            Instant.now(clock),
            status.value(),
            status.getReasonPhrase(),
            message,
            path,
            fieldErrors
        );
        return ResponseEntity.status(status).body(body);
    }
}
