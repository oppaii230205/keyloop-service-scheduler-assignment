# Design

## Context

The Java 21 Spring Boot and PostgreSQL foundation provides the agreed schema and seed data. See the system design and API contract for the target behavior. The foundation change remains unarchived; this change builds on its committed code.

## Goals / Non-Goals

**Goals:** Provide a small transactional booking and retrieval service with tested per-dealership allocation.

**Non-Goals:** Idempotency claim and replay, observability, cancellation and frontend work. This intermediate API is not the final retry-safe contract.

## Decisions

- Use Spring MVC and JDBC with one Spring-managed READ COMMITTED transaction. Lock the dealership row before availability queries and hold the lock through commit. Use parameterized queries and deterministic ID ordering.
- Validate request shape before database work; validate existence, ownership, future start, duration and qualification inside the booking operation. Return stable errors for invalid input, missing entities, business rules and capacity conflicts.
- Query half-open interval overlap for both resources, insert only after a pair is selected, and return success after commit. Existing exclusion constraints are a safeguard; handle known overlap errors only after rollback.
- Implement and test retrieval and persistent records; test concurrency using real PostgreSQL and controlled coordination rather than timing alone.
- Defer the idempotency header and replay entirely to the next change. Document that clients must not assume retry safety in this milestone. This temporary divergence from `docs/api-contract.md` must be removed when idempotency is delivered.

## Risks / Trade-offs

- [Contention] Dealership-wide locking serializes unrelated requests; keep transactions short and measure before considering narrower locks.
- [Retry] A lost response followed by retry may create a second appointment; do not treat the milestone as submission-ready.
- [Error handling] Commit or lock errors can be misclassified; map known failures outside the transaction and exercise error cases.

## Migration Plan

Use the existing schema migrations. No destructive database reset is needed. Roll back the application code if necessary; previously confirmed records remain in PostgreSQL.
