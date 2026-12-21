package com.keyloop.scheduler;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class IdempotencyRepository {
  private final JdbcTemplate jdbc;

  public IdempotencyRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public boolean claim(UUID key, String fingerprint) {
    jdbc.execute("SET LOCAL lock_timeout = '5s'");
    return !jdbc.query(
            """
            INSERT INTO idempotency_record (key, request_fingerprint, created_at)
            VALUES (?, ?, ?) ON CONFLICT (key) DO NOTHING RETURNING key
            """,
            (row, index) -> row.getObject(1, UUID.class),
            key,
            fingerprint,
            Instant.now().atOffset(ZoneOffset.UTC))
        .isEmpty();
  }

  public BookingResult replay(UUID key, String fingerprint) {
    var records =
        jdbc.query(
            """
            SELECT request_fingerprint, appointment_id, response_status, response_body
            FROM idempotency_record WHERE key = ?
            """,
            (row, index) ->
                new StoredResult(
                    row.getString("request_fingerprint"),
                    row.getObject("appointment_id", UUID.class),
                    (Integer) row.getObject("response_status"),
                    row.getString("response_body")),
            key);
    if (records.isEmpty())
      throw new IllegalStateException("Committed idempotency record was not found");
    var record = records.getFirst();
    if (!record.fingerprint().equals(fingerprint))
      throw new BookingException(
          409,
          "IDEMPOTENCY_KEY_REUSED",
          "This idempotency key was already used for a different booking request.");
    if (record.appointmentId() == null || record.status() == null || record.body() == null)
      throw new IllegalStateException("Idempotency record is incomplete");
    return new BookingResult(record.status(), record.appointmentId(), record.body());
  }

  public void complete(UUID key, Appointment appointment, String body) {
    int updated =
        jdbc.update(
            "UPDATE idempotency_record SET appointment_id=?, response_status=201, response_body=?"
                + " WHERE key=?",
            appointment.id(),
            body,
            key);
    if (updated != 1) throw new IllegalStateException("Could not complete idempotency record");
  }

  private record StoredResult(
      String fingerprint, UUID appointmentId, Integer status, String body) {}
}
