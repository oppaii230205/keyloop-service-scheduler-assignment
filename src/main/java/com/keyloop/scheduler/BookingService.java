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
  private final Clock clock;

  public BookingService(
      BookingRepository repository, IdempotencyRepository idempotency, Clock clock) {
    this.repository = repository;
    this.idempotency = idempotency;
    this.clock = clock;
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public BookingOutcome book(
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
      return new BookingOutcome(find(idempotency.findAppointmentId(key, fingerprint)), true);
    }
    repository.lockDealership(dealership);
    repository.validateCustomerAndVehicle(customer, vehicle);
    int durationMinutes = repository.findServiceDuration(service);
    if (!start.isAfter(clock.instant()))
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
    Instant created = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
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
    idempotency.complete(key, appointment.id());
    return new BookingOutcome(appointment, false);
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
