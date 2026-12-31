package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.ApiError;
import com.creneaulibre.backend.service.ApiException;
import com.creneaulibre.backend.service.SlotClaimException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Toutes les erreurs sortent au format { code, message }, y compris celles de Spring MVC. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler
    ResponseEntity<Object> handle(ApiException e) {
        return respond(e.getStatus(), new HttpHeaders(), e.getCode(), e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> handle(SlotClaimException e) {
        HttpStatus status = switch (e.getReason()) {
            case OFFER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case SLOT_ALREADY_CLAIMED, WAITLIST_ENTRY_INELIGIBLE -> HttpStatus.CONFLICT;
            case OFFER_EXPIRED -> HttpStatus.GONE;
        };
        return respond(status, new HttpHeaders(), e.getReason().name(), e.getMessage());
    }

    /** Interblocage, délai de verrou dépassé, version périmée ou contrainte violée : la requête peut être relancée. */
    @ExceptionHandler({ConcurrencyFailureException.class, DataIntegrityViolationException.class})
    ResponseEntity<Object> handleConflict(Exception e) {
        log.warn("Conflit d'accès aux données{}", stackTraceWithoutMessages(e));
        return respond(HttpStatus.CONFLICT, new HttpHeaders(), "CONFLICT",
                "La requête est en conflit avec une autre opération. Veuillez réessayer.");
    }

    @ExceptionHandler
    ResponseEntity<Object> handleUnexpected(Exception e) {
        log.error("Erreur inattendue{}", stackTraceWithoutMessages(e));
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, new HttpHeaders(), "INTERNAL_ERROR", "Erreur interne.");
    }

    /**
     * Types and stack frames of the exception and of all its causes, without their messages: the message of a database
     * driver or of a framework can quote the refused value, such as the phone, the email or the token of a patient.
     */
    static String stackTraceWithoutMessages(Throwable error) {
        StringBuilder text = new StringBuilder();
        java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Throwable current = error; current != null && seen.add(current); current = current.getCause()) {
            text.append('\n').append(current == error ? "" : "Caused by: ").append(current.getClass().getName());
            for (StackTraceElement frame : current.getStackTrace()) {
                text.append("\n\tat ").append(frame);
            }
            for (Throwable suppressed : current.getSuppressed()) {
                text.append("\n\tSuppressed: ").append(suppressed.getClass().getName());
                for (StackTraceElement frame : suppressed.getStackTrace()) {
                    text.append("\n\t\tat ").append(frame);
                }
            }
        }
        return text.toString();
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String details = e.getBindingResult().getAllErrors().stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .sorted()
                .collect(Collectors.joining(" ; "));
        return respond(status, headers, "VALIDATION_ERROR", "Requête invalide : " + details + ".");
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException e,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return respond(status, headers, "MALFORMED_REQUEST",
                "Corps de requête absent, JSON illisible ou valeur de type invalide.");
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException e, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        String name = e instanceof MethodArgumentTypeMismatchException mismatch
                ? mismatch.getName() : e.getPropertyName();
        return respond(status, headers, "INVALID_PARAMETER", "Valeur invalide pour le paramètre « " + name + " ».");
    }

    /** Point de passage de toutes les autres exceptions de Spring MVC (404, 405, 406, 415, etc.). */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("Erreur de traitement{}", stackTraceWithoutMessages(e));
        }
        ApiError error = StatusErrors.of(status);
        return respond(status, headers, error.code(), error.message());
    }

    private static ResponseEntity<Object> respond(
            HttpStatusCode status, HttpHeaders headers, String code, String message) {
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError(code, message));
    }
}
