package com.dev.api.common.controller;

import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.ForbiddenException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.exception.TooManyRequestsException;
import com.dev.api.common.exception.UnauthorizedException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Le seul endroit où une exception devient une réponse HTTP. Toutes les erreurs de l'API sortent au
 * format <a href="https://www.rfc-editor.org/rfc/rfc9457">RFC 9457</a> ({@code application/problem+json}) :
 * <pre>{@code {"type":"about:blank","title":"Not Found","status":404,"detail":"User 42 not found","instance":"/users/42"}}</pre>
 *
 * <table>
 *   <tr><th>Exception</th><th>HTTP</th></tr>
 *   <tr><td>{@link UnauthorizedException}</td><td>401</td></tr>
 *   <tr><td>{@link ForbiddenException}</td><td>403</td></tr>
 *   <tr><td>{@link NotFoundException}</td><td>404</td></tr>
 *   <tr><td>{@link ConflictException}</td><td>409</td></tr>
 *   <tr><td>{@link BusinessRuleException}</td><td>422</td></tr>
 *   <tr><td>{@link TooManyRequestsException}</td><td>429 + {@code Retry-After}</td></tr>
 *   <tr><td>Validation {@code @Valid} d'un corps, ou d'un {@code PATCH} ({@link MergePatch})</td><td>400 + {@code errors: {champ: message}}</td></tr>
 *   <tr><td>Erreurs Spring MVC (JSON illisible, paramètre manquant, 405, 413…)</td><td>leur code standard (hérité)</td></tr>
 *   <tr><td>Toute autre exception</td><td>500, <b>sans</b> le message (journalisé côté serveur), avec {@code traceId}</td></tr>
 * </table>
 *
 * Nouvelle exception métier → l'ajouter dans {@code domain/…/exception/} en étendant {@code DomainException},
 * puis une méthode ici, avec son {@code @ResponseStatus} : la doc d'API le lit pour documenter les opérations
 * qui déclarent cette exception ({@code throws}). Ne jamais mapper une exception d'infrastructure (SQL…) : l'adaptateur la traduit d'abord
 * en exception métier.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(UnauthorizedException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    ProblemDetail unauthorized(UnauthorizedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, e.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    ProblemDetail forbidden(ForbiddenException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, e.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    ProblemDetail notFound(NotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    ProblemDetail conflict(ConflictException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(BusinessRuleException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
    ProblemDetail businessRule(BusinessRuleException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
    }

    @ExceptionHandler(TooManyRequestsException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    ProblemDetail tooManyRequests(TooManyRequestsException e, HttpServletResponse response) {
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, e.retryAfter().toSeconds())));
        return ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
    }

    /** Validation hors {@code @Valid} ({@link MergePatch}) : même réponse qu'un corps invalide. */
    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ProblemDetail invalid(ConstraintViolationException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getConstraintViolations().forEach(v -> errors.putIfAbsent(v.getPropertyPath().toString(), v.getMessage()));
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
        problem.setProperty("errors", errors);
        return problem;
    }

    // hexa:anchor handlers

    /** Filet de sécurité : le détail technique reste dans les logs, jamais dans la réponse. */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    ProblemDetail unexpected(Exception e) {
        log.error("Unhandled exception", e);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
        String traceId = MDC.get("traceId");   // à citer au support : retrouve la requête dans les logs
        if (traceId != null) problem.setProperty("traceId", traceId);
        return problem;
    }

    /** Ajoute le détail par champ ({@code errors}) à la réponse 400 standard de Spring. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(f -> errors.putIfAbsent(f.getField(), f.getDefaultMessage()));

        ProblemDetail body = e.getBody();
        body.setDetail("Validation failed");
        body.setProperty("errors", errors);
        return handleExceptionInternal(e, body, headers, status, request);
    }
}
