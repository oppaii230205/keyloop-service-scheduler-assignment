# Appointment booking specification

## Purpose

Enable appointment requests and retrieval while protecting dealership resource availability throughout the service period.

## ADDED Requirements

### Requirement: Confirm eligible bookings
The system SHALL persist and return a confirmed appointment when a valid request has an eligible technician and bay available for its entire service duration.

#### Scenario: Available resources
- **WHEN** a valid request is made for an available period
- **THEN** the system returns a created appointment associating customer, vehicle, service, dealership, technician, bay, start and calculated end.

### Requirement: Validate booking information
The system SHALL reject invalid input, missing entities, a customer and vehicle mismatch, and starts that are not in the future.

#### Scenario: Customer and vehicle mismatch
- **WHEN** a request identifies a vehicle owned by another customer
- **THEN** the system rejects the booking and persists no appointment.

#### Scenario: Unknown reference
- **WHEN** a request refers to a nonexistent service type
- **THEN** the system returns a not-found outcome and persists no appointment.

#### Scenario: Malformed or past start
- **WHEN** a request has a malformed, offset-free, or past start time
- **THEN** the system rejects it and persists no appointment.

### Requirement: Allocate qualified and available resources
The system SHALL allocate only a technician with the service qualification and a bay at the requested dealership, both free for the entire interval.

#### Scenario: No qualified technician
- **WHEN** no qualified technician is available for the requested period
- **THEN** the system returns a capacity conflict and creates no appointment.

#### Scenario: Overlap at either resource
- **WHEN** every eligible technician or every bay is occupied during any part of the requested interval
- **THEN** the system returns a capacity conflict and creates no appointment.

#### Scenario: Adjacent appointments
- **WHEN** a requested interval begins exactly when existing use of the resources ends
- **THEN** those resources are considered available.

### Requirement: Coordinate competing requests
The system SHALL prevent overlapping confirmed bookings for the same technician or bay when booking requests are concurrent.

#### Scenario: One available pair
- **WHEN** two overlapping requests compete for the only eligible technician and bay
- **THEN** exactly one is confirmed and the other receives a capacity conflict.

#### Scenario: Two available pairs
- **WHEN** two overlapping requests can each use a distinct eligible technician and bay
- **THEN** both can be confirmed with nonconflicting resources.

### Requirement: Retrieve appointments
The system SHALL return a persisted appointment by identifier or a not-found outcome if absent.

#### Scenario: Existing appointment
- **WHEN** a client retrieves a confirmed appointment by ID
- **THEN** the system returns its saved details.

#### Scenario: Missing appointment
- **WHEN** a client retrieves an unknown appointment ID
- **THEN** the system returns not found.
