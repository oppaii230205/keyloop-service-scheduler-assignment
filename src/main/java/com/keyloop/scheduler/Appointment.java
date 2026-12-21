package com.keyloop.scheduler;

import java.time.Instant;
import java.util.UUID;

public record Appointment(
    UUID id,
    UUID customerId,
    UUID vehicleId,
    UUID dealershipId,
    UUID serviceTypeId,
    UUID technicianId,
    UUID serviceBayId,
    Instant startTime,
    Instant endTime,
    Instant createdAt) {}
