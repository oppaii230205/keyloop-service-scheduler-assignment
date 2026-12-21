# Booking idempotency specification

## Purpose

Allow clients to retry a successful appointment creation without creating a duplicate booking.

## ADDED Requirements

### Requirement: Booking key is required
The system SHALL require a valid UUID idempotency key for appointment creation.

#### Scenario: Missing or invalid key
- **WHEN** a booking request omits the key or supplies an invalid UUID
- **THEN** the system returns 400 and creates no appointment.

### Requirement: Successful requests are replayed
The system SHALL return 201, the same appointment Location, and the current appointment representation for a retry with the same key and equivalent booking details.

#### Scenario: Response lost after commit
- **WHEN** a successfully committed request is retried with the same key and equivalent details
- **THEN** the same appointment is returned and no additional appointment is created.

#### Scenario: Equivalent timestamp offset
- **WHEN** a retry expresses the same start instant with a different offset
- **THEN** the request is treated as equivalent and the same appointment is returned.

#### Scenario: Start has passed after success
- **WHEN** a successful booking is retried after its start time
- **THEN** the same appointment is returned.

### Requirement: Key reuse with different details is rejected
The system SHALL reject a committed successful key reused for different normalized booking details.

#### Scenario: Changed start time
- **WHEN** a client uses a successful key with a different requested start instant
- **THEN** the system returns an idempotency conflict and creates no additional appointment.

### Requirement: Concurrent key claims are coordinated
The system SHALL ensure concurrent equivalent requests using the same key create at most one successful appointment.

#### Scenario: Simultaneous matching requests
- **WHEN** two identical requests use the same new key concurrently and the first succeeds
- **THEN** both receive the same confirmation and only one appointment is committed.

#### Scenario: Simultaneous different requests
- **WHEN** two requests with different details use the same new key concurrently and one succeeds
- **THEN** the other receives an idempotency conflict and no second appointment is created.

### Requirement: Failed attempts are not retained
The system SHALL roll back an unsuccessful key claim together with any uncommitted booking changes.

#### Scenario: Retry after capacity failure
- **WHEN** a request fails for unavailable capacity and is later retried with the same key
- **THEN** the later request is evaluated as a new attempt.

#### Scenario: Failure after appointment insert
- **WHEN** the operation fails after inserting an appointment but before commit
- **THEN** neither the appointment nor a successful key record is committed.
