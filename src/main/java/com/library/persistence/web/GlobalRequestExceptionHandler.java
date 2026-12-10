package com.library.persistence.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

/**
 * Translates malformed HTTP JSON payloads and wrong-type query/path parameters
 * into structured 400 Bad Request responses while logging warnings via SLF4J.
 */
@RestControllerAdvice
public class GlobalRequestExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalRequestExceptionHandler.class);

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadableJson(HttpMessageNotReadableException ex) {
        log.warn("Rejected malformed HTTP JSON payload: {}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.badRequest().body(Map.of(
            "error", "Malformed JSON request body."
        ));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Rejected wrong-type HTTP parameter '{}': {}", ex.getName(), ex.getMessage());
        return ResponseEntity.badRequest().body(Map.of(
            "error", "Invalid parameter type for '" + ex.getName() + "'."
        ));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, String>> handleMissingParam(MissingServletRequestParameterException ex) {
        log.warn("Missing required HTTP parameter '{}'.", ex.getParameterName());
        return ResponseEntity.badRequest().body(Map.of(
            "error", "Missing required request parameter '" + ex.getParameterName() + "'."
        ));
    }
}
