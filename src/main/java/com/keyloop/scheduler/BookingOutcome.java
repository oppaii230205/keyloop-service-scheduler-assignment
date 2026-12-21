package com.keyloop.scheduler;

public record BookingOutcome(Appointment appointment, boolean replayed) {}
