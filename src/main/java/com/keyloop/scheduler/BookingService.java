package com.keyloop.scheduler;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BookingService {
  private final BookingRepository repository;
  private final IdempotencyRepository idempotency;
  private final tools.jackson.databind.ObjectMapper mapper;

  public BookingService(
      BookingRepository repository,
      IdempotencyRepository idempotency,
      tools.jackson.databind.ObjectMapper mapper) {
    this.repository = repository;
    this.idempotency = idempotency;
    this.mapper = mapper;
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public BookingResult book(
      UUID key, UUID customer, UUID vehicle, UUID dealership, UUID service, Instant start) {
    String fingerprint =
        String.join(
            "|",
            customer.toString(),
            vehicle.toString(),
            dealership.toString(),
            service.toString(),
            start.toString());
    if (!idempotency.claim(key, fingerprint)) {
      return idempotency.replay(key, fingerprint);
    }
    repository.lockDealership(dealership);
    repository.validateCustomerAndVehicle(customer, vehicle);
    int durationMinutes = repository.findServiceDuration(service);
    if (!start.isAfter(Instant.now()))
      throw new BookingException(
          422, "START_TIME_IN_PAST", "The start time must be in the future.");
    Instant end = start.plusSeconds(durationMinutes * 60L);
    var startUtc = OffsetDateTime.ofInstant(start, ZoneOffset.UTC);
    var endUtc = OffsetDateTime.ofInstant(end, ZoneOffset.UTC);
    var technicians = repository.findAvailableTechnician(dealership, service, startUtc, endUtc);
    var bays = repository.findAvailableBay(dealership, startUtc, endUtc);
    if (technicians.isEmpty() || bays.isEmpty())
      throw new BookingException(
          409,
          "CAPACITY_UNAVAILABLE",
          "No suitable technician and service bay are available for the requested time.");
    UUID id = UUID.randomUUID();
    Instant created = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    Appointment appointment =
        new Appointment(
            id,
            customer,
            vehicle,
            dealership,
            service,
            technicians.getFirst(),
            bays.getFirst(),
            start,
            end,
            created);
    repository.insert(appointment);
    String body = mapper.writeValueAsString(appointment);
    idempotency.complete(key, appointment, body);
    return new BookingResult(201, appointment.id(), body);
  }

  public Appointment find(UUID id) {
    return repository
        .findAppointment(id)
        .orElseThrow(
            () ->
                new BookingException(
                    404, "APPOINTMENT_NOT_FOUND", "The requested appointment was not found."));
  }
}
