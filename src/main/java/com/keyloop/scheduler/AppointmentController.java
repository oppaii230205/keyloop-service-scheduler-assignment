package com.keyloop.scheduler;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/appointments")
public class AppointmentController {
  private final BookingService bookings;

  public AppointmentController(BookingService bookings) {
    this.bookings = bookings;
  }

  public record Request(
      String customerId,
      String vehicleId,
      String dealershipId,
      String serviceTypeId,
      String startTime) {}

  @PostMapping
  public ResponseEntity<Appointment> create(
      @RequestHeader(value = "Idempotency-Key", required = false) String key,
      @RequestBody Request r,
      HttpServletRequest request) {
    UUID idempotencyKey = parseUuid(key);
    UUID customer = parseUuid(r.customerId()),
        vehicle = parseUuid(r.vehicleId()),
        dealer = parseUuid(r.dealershipId()),
        service = parseUuid(r.serviceTypeId());
    Instant start;
    try {
      start = OffsetDateTime.parse(r.startTime()).toInstant();
    } catch (RuntimeException e) {
      throw new BookingException(
          400, "INVALID_REQUEST", "Start time must include a valid UTC offset.");
    }
    if (!start.equals(start.truncatedTo(ChronoUnit.MICROS)))
      throw new BookingException(
          400, "INVALID_REQUEST", "Start time precision must not exceed microseconds.");
    BookingOutcome outcome =
        bookings.book(idempotencyKey, customer, vehicle, dealer, service, start);
    request.setAttribute(
        BookingObservabilityFilter.OUTCOME, outcome.replayed() ? "replay" : "created");
    Appointment appointment = outcome.appointment();
    return ResponseEntity.created(URI.create("/api/v1/appointments/" + appointment.id()))
        .body(appointment);
  }

  @GetMapping("/{id}")
  public Appointment get(@PathVariable String id) {
    return bookings.find(parseUuid(id));
  }

  private UUID parseUuid(String value) {
    try {
      if (value == null || !value.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
        throw new IllegalArgumentException();
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw new BookingException(400, "INVALID_REQUEST", "Identifiers must be valid UUIDs.");
    }
  }
}
