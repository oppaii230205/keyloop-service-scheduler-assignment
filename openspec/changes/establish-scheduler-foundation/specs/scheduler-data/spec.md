# Scheduler data specification

## Purpose

Provide durable reference and appointment data with integrity rules that protect dealership booking resources.

## ADDED Requirements

### Requirement: Repeatable initial data
The system SHALL provide a repeatable setup with reference data sufficient to demonstrate an eligible booking.

#### Scenario: Clean database setup
- **WHEN** a new empty database is initialized using the documented process
- **THEN** it contains a customer and owned vehicle, a dealership, a service type, an appropriately qualified technician, and a bay.

### Requirement: Valid resource relationships
The system SHALL reject appointment records that associate a vehicle with the wrong customer or a technician or bay with the wrong dealership.

#### Scenario: Technician from another dealership
- **WHEN** an appointment references a technician belonging to a different dealership
- **THEN** the database rejects the record.

#### Scenario: Bay from another dealership
- **WHEN** an appointment references a service bay belonging to a different dealership
- **THEN** the database rejects the record.

#### Scenario: Mismatched customer
- **WHEN** an appointment references a vehicle belonging to a different customer
- **THEN** the database rejects the record.

### Requirement: Existing reference records
The system SHALL reject records that reference nonexistent required entities.

#### Scenario: Missing appointment reference
- **WHEN** an appointment references a nonexistent service type
- **THEN** the database rejects the record.

#### Scenario: Missing qualification reference
- **WHEN** a service type references a nonexistent qualification
- **THEN** the database rejects the record.

### Requirement: Positive service duration
The system SHALL reject service types with a duration of zero or less.

#### Scenario: Nonpositive service duration
- **WHEN** a service type is saved with a zero or negative duration
- **THEN** the database rejects the record.

### Requirement: Valid appointment periods
The system SHALL reject appointment periods whose end is not later than their start.

#### Scenario: Invalid interval
- **WHEN** an appointment ends at or before its start
- **THEN** the database rejects the record.

### Requirement: Exclusive resource reservations
The system SHALL reject overlapping appointments for the same technician or service bay.

#### Scenario: Technician overlap
- **WHEN** a new appointment overlaps an existing appointment for the same technician
- **THEN** the database rejects the record.

#### Scenario: Bay overlap
- **WHEN** a new appointment overlaps an existing appointment for the same bay
- **THEN** the database rejects the record.

#### Scenario: Back-to-back appointments
- **WHEN** an appointment starts exactly when another using the same resources ends
- **THEN** the database accepts it if all other constraints are satisfied.

### Requirement: Persistent booking records
The system SHALL persist appointment and idempotency data in PostgreSQL.

#### Scenario: Database restart
- **WHEN** valid committed records are written and the database restarts without deleting its volume
- **THEN** those records remain available.
