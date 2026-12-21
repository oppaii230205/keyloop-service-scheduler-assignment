# Design

## Context

The repository contains an agreed design and no service implementation. The schema and transaction details are in `docs/database-schema.md` and `docs/transaction-and-idempotency.md`.

## Goals / Non-Goals

**Goals:** Make the service and durable reference data reproducible and make core database integrity independently verifiable.

**Non-Goals:** Booking endpoints, availability allocation, checking technician qualification during booking, idempotency processing, observability, and production deployment are future changes. This foundation enforces qualification references but does not claim to reject an unqualified technician assignment on its own.

## Decisions

- Use Java 21 and Spring Boot with Maven wrapper. Java 21 is installed locally; verify its executable and use a compatible supported Spring Boot release during implementation. The exact version remains to be selected.
- Use PostgreSQL with versioned migrations and Docker Compose for local development. Migrations explicitly install `btree_gist` and create technician and bay exclusion constraints. Confirm extension permissions in the chosen container.
- Use Testcontainers with real PostgreSQL for integration checks. Docker is reachable; pin compatible image and library versions during implementation. An in-memory database cannot validate PostgreSQL locking or exclusion behavior reliably.
- Seed deterministic reference IDs and document their meaning. Keep seed execution repeatable without overwriting user data. Avoid committed production credentials; use local-only configuration.
- Apply composite foreign keys to protect vehicle ownership and dealership resource relationships. Idempotency result fields must permit the transaction's intermediate claim; later booking logic must never commit an incomplete result.

## Risks / Trade-offs

- [Environment] Docker must be running for database tests → document prerequisites and distinguish setup failure from test failure.
- [Scope] Schema exists before booking logic → do not describe booking or idempotency behavior as implemented.
- [Coupling] PostgreSQL-specific constraints reduce portability → intentional for correctness and real-database testing.

## Migration Plan

For a fresh local database, start PostgreSQL and run migrations before seeding. Verify a second startup leaves existing data intact. For this greenfield exercise, rollback means stopping the application and restoring a backup or rebuilding an explicitly disposable development database; never delete existing data automatically.
