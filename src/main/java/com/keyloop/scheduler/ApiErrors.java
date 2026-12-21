package com.keyloop.scheduler;

import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiErrors {
  public record Error(String code, String message) {}

  @ExceptionHandler(BookingException.class)
  ResponseEntity<Error> booking(BookingException e) {
    return ResponseEntity.status(e.status()).body(new Error(e.code(), e.getMessage()));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Error> malformed() {
    return ResponseEntity.badRequest()
        .body(new Error("INVALID_REQUEST", "The request body is invalid."));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<Error> integrity(DataIntegrityViolationException e) {
    for (Throwable t = e; t != null; t = t.getCause())
      if (t instanceof SQLException sql && "23P01".equals(sql.getSQLState()))
        return ResponseEntity.status(409)
            .body(
                new Error(
                    "CAPACITY_UNAVAILABLE", "The selected resources are no longer available."));
    return ResponseEntity.internalServerError()
        .body(new Error("INTERNAL_ERROR", "The request could not be processed."));
  }
}
