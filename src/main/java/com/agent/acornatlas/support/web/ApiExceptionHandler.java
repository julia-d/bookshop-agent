package com.agent.acornatlas.support.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import lombok.extern.slf4j.Slf4j;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.Errors;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.agent.acornatlas.support.agent.exception.AwaitingApprovalException;
import com.agent.acornatlas.support.agent.exception.SessionBusyException;
import com.agent.acornatlas.support.agent.exception.SessionCustomerMismatchException;
import com.agent.acornatlas.support.web.dto.FieldMessage;

/**
 * Every API error is an RFC 9457 problem ({@code application/problem+json}) with a {@code code}
 * property the UI can switch on, and for invalid input an {@code errors} list of
 * {@code {field, message}}. Spring's own exceptions (bad JSON, 404s from
 * {@code ResponseStatusException}, ...) come from the base class; unexpected exceptions become a
 * 500 without their message, so no internals (SQL, URLs, stack details) reach the browser.
 */
@Slf4j
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(SessionBusyException.class)
    ProblemDetail sessionBusy(SessionBusyException ex) {
        return problem(HttpStatus.CONFLICT, "session-busy", ex.getMessage());
    }

    @ExceptionHandler(AwaitingApprovalException.class)
    ProblemDetail awaitingApproval(AwaitingApprovalException ex) {
        return problem(HttpStatus.CONFLICT, "awaiting-approval", ex.getMessage());
    }

    @ExceptionHandler(SessionCustomerMismatchException.class)
    ProblemDetail sessionCustomerMismatch(SessionCustomerMismatchException ex) {
        return problem(HttpStatus.CONFLICT, "session-customer-mismatch", ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception ex) {
        log.error("Unexpected error in an API call", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "Something went wrong.");
    }

    /** An invalid {@code @Valid @RequestBody} when no other parameter has constraints. */
    @Override
    protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return invalid(ex.getBody(), errorsOf(ex.getBindingResult()), ex, headers, status, request);
    }

    /** Invalid parameters, the request body included, when Spring's method validation runs. */
    @Override
    protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldMessage> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            if (result instanceof Errors beanErrors) {
                errors.addAll(errorsOf(beanErrors));
            }
            else {
                String name = result.getMethodParameter().getParameterName();
                result.getResolvableErrors().forEach(error -> errors.add(new FieldMessage(name, error.getDefaultMessage())));
            }
        });
        return invalid(ex.getBody(), errors, ex, headers, status, request);
    }

    /** Adds a {@code code} to every problem that doesn't have one yet, e.g. {@code not-found}. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        // The base class creates the body of ErrorResponse exceptions (e.g. ResponseStatusException) here
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem
                && (problem.getProperties() == null || !problem.getProperties().containsKey("code"))) {
            problem.setProperty("code", codeOf(statusCode));
        }
        return response;
    }

    private ResponseEntity<Object> invalid(ProblemDetail problem, List<FieldMessage> errors, Exception ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        problem.setDetail("The request has invalid fields.");
        problem.setProperty("code", "validation-failed");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    private static List<FieldMessage> errorsOf(Errors errors) {
        List<FieldMessage> result = new ArrayList<>();
        errors.getFieldErrors().forEach(error -> result.add(new FieldMessage(error.getField(), error.getDefaultMessage())));
        errors.getGlobalErrors().forEach(error -> result.add(new FieldMessage(error.getObjectName(), error.getDefaultMessage())));
        return result;
    }

    private static ProblemDetail problem(HttpStatus status, String code, @Nullable String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }

    private static String codeOf(HttpStatusCode status) {
        HttpStatus known = HttpStatus.resolve(status.value());
        return known == null ? "http-" + status.value() : known.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

}
