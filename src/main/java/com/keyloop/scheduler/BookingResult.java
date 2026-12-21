package com.keyloop.scheduler;

import java.util.UUID;

public record BookingResult(int status, UUID appointmentId, String body) {}
