package dev.alphakde.aptdash.web;

import jakarta.mail.MessagingException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;

/** Turns upstream failures (city data sites, Gmail) into readable JSON errors for the UI. */
@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler({RestClientException.class, MessagingException.class})
    public ResponseEntity<Map<String, String>> upstream(Exception e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler({IllegalStateException.class, IllegalArgumentException.class})
    public ResponseEntity<Map<String, String>> badRequest(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
