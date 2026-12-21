# Proposal

## Why

The scheduler currently has an agreed design but no executable service or durable data model. A reproducible foundation will let subsequent booking and idempotency work be implemented and verified against real PostgreSQL.

## What Changes

- Create a Java 21 Spring Boot application with Maven wrapper and local PostgreSQL setup.
- Add versioned migrations for the agreed reference data, appointments, idempotency records, and integrity constraints.
- Supply deterministic demonstration seed data and real-PostgreSQL integration checks.
- Document clean setup and test commands. Booking endpoints and idempotency processing remain later changes.

## Capabilities

### New Capabilities

- `scheduler-data`: Persistent dealership reference data and booking data integrity.

### Modified Capabilities

None.

## Impact

Adds application and database scaffolding, Java dependencies, migration and seed files, container configuration, and integration tests. Requires Java 21 and a running Docker engine for the proposed local database and tests. No booking API is delivered in this change.
