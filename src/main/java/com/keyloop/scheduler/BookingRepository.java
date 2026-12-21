package com.keyloop.scheduler;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BookingRepository {
  private final JdbcTemplate jdbc;

  public BookingRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void lockDealership(UUID dealershipId) {
    if (jdbc.query(
            "SELECT id FROM dealership WHERE id=? FOR UPDATE",
            (row, number) -> row.getObject(1),
            dealershipId)
        .isEmpty()) {
      throw new BookingException(
          404, "DEALERSHIP_NOT_FOUND", "The requested dealership was not found.");
    }
  }

  public void validateCustomerAndVehicle(UUID customerId, UUID vehicleId) {
    if (jdbc.query(
            "SELECT id FROM customer WHERE id=?", (row, number) -> row.getObject(1), customerId)
        .isEmpty()) {
      throw new BookingException(
          404, "CUSTOMER_NOT_FOUND", "The requested customer was not found.");
    }
    var owners =
        jdbc.query(
            "SELECT customer_id FROM vehicle WHERE id=?",
            (row, number) -> row.getObject(1, UUID.class),
            vehicleId);
    if (owners.isEmpty()) {
      throw new BookingException(404, "VEHICLE_NOT_FOUND", "The requested vehicle was not found.");
    }
    if (!owners.getFirst().equals(customerId)) {
      throw new BookingException(
          422,
          "VEHICLE_CUSTOMER_MISMATCH",
          "The vehicle does not belong to the specified customer.");
    }
  }

  public int findServiceDuration(UUID serviceId) {
    var durations =
        jdbc.query(
            "SELECT duration_minutes FROM service_type WHERE id=?",
            (row, number) -> row.getInt(1),
            serviceId);
    if (durations.isEmpty()) {
      throw new BookingException(
          404, "SERVICE_TYPE_NOT_FOUND", "The requested service type was not found.");
    }
    return durations.getFirst();
  }

  public List<UUID> findAvailableTechnician(
      UUID dealershipId, UUID serviceId, OffsetDateTime start, OffsetDateTime end) {
    return jdbc.query(
        """
        SELECT t.id FROM technician t JOIN technician_qualification tq ON tq.technician_id=t.id
        JOIN service_type s ON s.required_qualification_id=tq.qualification_id
        WHERE t.dealership_id=? AND s.id=? AND NOT EXISTS (
          SELECT 1 FROM appointment a WHERE a.technician_id=t.id AND a.starts_at < ? AND ? < a.ends_at)
        ORDER BY t.id LIMIT 1
        """,
        (row, number) -> row.getObject(1, UUID.class),
        dealershipId,
        serviceId,
        end,
        start);
  }

  public List<UUID> findAvailableBay(UUID dealershipId, OffsetDateTime start, OffsetDateTime end) {
    return jdbc.query(
        """
        SELECT b.id FROM service_bay b WHERE b.dealership_id=? AND NOT EXISTS (
          SELECT 1 FROM appointment a WHERE a.service_bay_id=b.id AND a.starts_at < ? AND ? < a.ends_at)
        ORDER BY b.id LIMIT 1
        """,
        (row, number) -> row.getObject(1, UUID.class),
        dealershipId,
        end,
        start);
  }

  public void insert(Appointment appointment) {
    jdbc.update(
        "INSERT INTO appointment"
            + " (id,customer_id,vehicle_id,dealership_id,service_type_id,technician_id,service_bay_id,starts_at,ends_at,created_at)"
            + " VALUES (?,?,?,?,?,?,?,?,?,?)",
        appointment.id(),
        appointment.customerId(),
        appointment.vehicleId(),
        appointment.dealershipId(),
        appointment.serviceTypeId(),
        appointment.technicianId(),
        appointment.serviceBayId(),
        appointment.startTime().atOffset(ZoneOffset.UTC),
        appointment.endTime().atOffset(ZoneOffset.UTC),
        appointment.createdAt().atOffset(ZoneOffset.UTC));
  }

  public Optional<Appointment> findAppointment(UUID id) {
    return jdbc
        .query(
            "SELECT * FROM appointment WHERE id=?",
            (row, number) ->
                new Appointment(
                    row.getObject("id", UUID.class),
                    row.getObject("customer_id", UUID.class),
                    row.getObject("vehicle_id", UUID.class),
                    row.getObject("dealership_id", UUID.class),
                    row.getObject("service_type_id", UUID.class),
                    row.getObject("technician_id", UUID.class),
                    row.getObject("service_bay_id", UUID.class),
                    row.getObject("starts_at", OffsetDateTime.class).toInstant(),
                    row.getObject("ends_at", OffsetDateTime.class).toInstant(),
                    row.getObject("created_at", OffsetDateTime.class).toInstant()),
            id)
        .stream()
        .findFirst();
  }
}
