# Booking observability specification

## Purpose

Make booking outcomes and latency inspectable while protecting sensitive request information.

## ADDED Requirements

### Requirement: Correlate request events
The system SHALL associate booking request events with a server-generated correlation identifier that is returned to the client.

#### Scenario: Booking request
- **WHEN** a booking request is processed
- **THEN** its response contains a correlation identifier and its relevant structured outcome log uses that identifier.

#### Scenario: Retry is a separate request
- **WHEN** a client retries a booking
- **THEN** the retry receives its own correlation identifier regardless of the idempotency key.

### Requirement: Record booking outcomes
The system SHALL distinguish newly committed bookings, successful idempotency replays, capacity conflicts, idempotency key conflicts, temporary failures, and unexpected failures in its observable outcome signals.

#### Scenario: Capacity unavailable
- **WHEN** a booking is rejected because resources are unavailable
- **THEN** it is recorded as a capacity conflict rather than a server error.

#### Scenario: Booking commit fails
- **WHEN** a new booking fails to commit
- **THEN** it is not recorded as a newly committed booking.

#### Scenario: Successful retry
- **WHEN** a successful booking is retried with the same key and equivalent request
- **THEN** it is recorded as a replay rather than a new booking.

### Requirement: Inspect operational metrics
The system SHALL provide a local inspection mechanism for request count and latency and bounded booking outcome counts.

#### Scenario: Inspect booking signals
- **WHEN** an operator performs a booking and inspects the documented local metrics
- **THEN** the appropriate outcome count and request timing information are available.

### Requirement: Protect sensitive and high-cardinality data
The system SHALL avoid logging customer names, contact details, VINs, request bodies and raw idempotency keys, and SHALL exclude request and entity identifiers from metric labels.

#### Scenario: Booking request contains identifiers
- **WHEN** a booking is processed and its log and metric signals are inspected
- **THEN** logs do not contain the raw idempotency key or request body and metric labels do not contain request or entity identifiers.
