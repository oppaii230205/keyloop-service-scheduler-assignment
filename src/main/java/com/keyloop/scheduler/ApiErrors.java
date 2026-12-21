package com.keyloop.scheduler;

import jakarta.servlet.http.HttpServletRequest;
import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiErrors {
  public record Error(String code, String message) {}

  @ExceptionHandler(BookingException.class)
  ResponseEntity<Error> booking(BookingException e, HttpServletRequest request) {
    request.setAttribute(
        BookingObservabilityFilter.OUTCOME,
        switch (e.code()) {
          case "CAPACITY_UNAVAILABLE" -> "capacity_conflict";
          case "IDEMPOTENCY_KEY_REUSED" -> "key_conflict";
          default -> "invalid_request";
        });
    return ResponseEntity.status(e.status()).body(new Error(e.code(), e.getMessage()));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Error> malformed(HttpServletRequest request) {
    request.setAttribute(BookingObservabilityFilter.OUTCOME, "invalid_request");
    return ResponseEntity.badRequest()
        .body(new Error("INVALID_REQUEST", "The request body is invalid."));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<Error> integrity(DataIntegrityViolationException e, HttpServletRequest request) {
    for (Throwable t = e; t != null; t = t.getCause())
      if (t instanceof SQLException sql && "23P01".equals(sql.getSQLState())) {
        request.setAttribute(BookingObservabilityFilter.OUTCOME, "capacity_conflict");
        return ResponseEntity.status(409)
            .body(
                new Error(
                    "CAPACITY_UNAVAILABLE", "The selected resources are no longer available."));
      }
    return ResponseEntity.internalServerError()
        .body(new Error("INTERNAL_ERROR", "The request could not be processed."));
  }

  @ExceptionHandler(org.springframework.dao.DataAccessException.class)
  ResponseEntity<Error> database(
      org.springframework.dao.DataAccessException exception, HttpServletRequest request) {
    for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql
          && ("55P03".equals(sql.getSQLState()) || "57014".equals(sql.getSQLState()))) {
        request.setAttribute(BookingObservabilityFilter.OUTCOME, "temporary_failure");
        return ResponseEntity.status(503)
            .body(
                new Error(
                    "BOOKING_TEMPORARILY_UNAVAILABLE",
                    "The booking could not be processed. Please retry using the same idempotency"
                        + " key."));
      }
    }
    return ResponseEntity.internalServerError()
        .body(new Error("INTERNAL_ERROR", "The request could not be processed."));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<Error> unexpected(Exception exception) {
    return ResponseEntity.internalServerError()
        .body(new Error("INTERNAL_ERROR", "The request could not be processed."));
  }
}
