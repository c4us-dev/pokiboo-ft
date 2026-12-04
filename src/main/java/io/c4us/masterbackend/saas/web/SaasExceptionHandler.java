package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.exception.ResourceNotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Compléments au GlobalExceptionHandler, limités aux contrôleurs SaaS
 * (le comportement des endpoints historiques reste inchangé). Même format de réponse.
 */
@RestControllerAdvice(basePackages = "io.c4us.masterbackend.saas.web")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SaasExceptionHandler {

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String, Object>> introuvable(ResourceNotFoundException ex) {
        return reponse(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", ex.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
                       MissingServletRequestPartException.class})
    public ResponseEntity<Map<String, Object>> illisible(Exception ex) {
        return reponse(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Requête invalide.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> tropGros(MaxUploadSizeExceededException ex) {
        return reponse(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENT", "Fichier trop volumineux.");
    }

    private static ResponseEntity<Map<String, Object>> reponse(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("code", code);
        body.put("message", message);
        return new ResponseEntity<>(body, status);
    }
}
