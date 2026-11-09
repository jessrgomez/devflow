package com.devflow.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Every error is an RFC 9457 problem: { status, title, detail, code, ... }. "detail"
 * is a message the UI can show as is; "code" is a stable reason for clients that
 * act on errors themselves (ErrorCodes); validation errors add "errors" with
 * { fieldName: message }. Spring MVC's own errors (unknown URL, wrong method,
 * bad parameter...) use the same format through the base class.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, ex.getMessage());
    }

    @ExceptionHandler(UnauthorizedException.class)
    ProblemDetail unauthorized(UnauthorizedException ex) {
        return problem(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHORIZED, ex.getMessage());
    }

    /** Refusals are logged (who, what), so repeated attempts at something not allowed can be reviewed. */
    @ExceptionHandler(ForbiddenException.class)
    ProblemDetail forbidden(ForbiddenException ex, jakarta.servlet.http.HttpServletRequest request) {
        java.security.Principal principal = request.getUserPrincipal();
        log.warn("403 {} {} for {}: {}", request.getMethod(), request.getRequestURI(),
                principal == null ? "anonymous" : principal.getName(), ex.getMessage());
        return problem(HttpStatus.FORBIDDEN, ex.code(), ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    ProblemDetail stateConflict(ConflictException ex) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, ex.code(), ex.getMessage());
        if (ex.current() != null) {
            problem.setProperty("current", ex.current());
        }
        return problem;
    }

    /** A record versioned with @Version was saved by someone else between this request's read and write. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ProblemDetail outdated(OptimisticLockingFailureException ex) {
        log.warn("Write rejected, the record changed meanwhile: {}", ex.getMessage());
        return problem(HttpStatus.CONFLICT, ErrorCodes.VERSION_CONFLICT,
                "Someone else changed this at the same time, so your change wasn't saved. Reload and try again.");
    }

    /** A lock wait or deadlock with another change: nothing was saved, and trying again usually works. */
    @ExceptionHandler(ConcurrencyFailureException.class)
    ProblemDetail busy(ConcurrencyFailureException ex) {
        log.warn("Write stopped by a concurrent change: {}", ex.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, ErrorCodes.WRITE_CONFLICT,
                "This change conflicts with other changes saved at the same time. Reload and try again.");
    }

    @ExceptionHandler(TooManyRequestsException.class)
    ResponseEntity<ProblemDetail> tooManyRequests(TooManyRequestsException ex) {
        long seconds = Math.max(1, ex.retryAfter().toSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                .body(problem(HttpStatus.TOO_MANY_REQUESTS, ErrorCodes.RATE_LIMITED, ex.getMessage()));
    }

    @ExceptionHandler(ValidationException.class)
    ProblemDetail invalid(ValidationException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, ex.getMessage());
        problem.setProperty("errors", ex.errors());
        return problem;
    }

    /** A unique key or foreign key stopped the write, e.g. two people saving at the same moment. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail conflict(DataIntegrityViolationException ex) {
        log.warn("Write rejected by the database: {}", ex.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, ErrorCodes.WRITE_CONFLICT,
                "This change conflicts with other changes saved at the same time. Reload and try again.");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.SERVER_ERROR,
                "Something went wrong on the server. Try again.");
    }

    /** Spring MVC's own errors (base class): the code follows the status, unless one was set. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode statusCode,
            WebRequest request) {
        if (body instanceof ProblemDetail problem
                && (problem.getProperties() == null || !problem.getProperties().containsKey("code"))) {
            problem.setProperty("code", ErrorCodes.forStatus(statusCode));
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status,
                "The request body isn't valid JSON, or a field has the wrong type.");
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status,
                "Files can be up to 10 MB, and a result can have up to 6 evidence items.");
        problem.setProperty("code", ErrorCodes.UPLOAD_TOO_LARGE);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
