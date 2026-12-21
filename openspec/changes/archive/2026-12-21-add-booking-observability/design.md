# Design

## Context

The application uses Spring MVC, JDBC, transactional booking and PostgreSQL-backed idempotency. `SYSTEM_DESIGN.md` defines privacy and observability goals. Existing API behavior and booking atomicity must remain unchanged.

## Goals / Non-Goals

**Goals:** Provide understandable, inspectable logs and low-cardinality metrics for booking operations, including committed results and replays.

**Non-Goals:** Distributed tracing infrastructure, production dashboards and alerts, authentication implementation, or a new deployment architecture.

## Decisions

- Use Spring Boot Actuator and Micrometer, subject to verifying dependencies compatible with the project's Spring Boot version. Prefer built-in HTTP request timers and a small booking-outcome counter over a separate metrics backend. Document actual metric names and access after implementation; do not promise unverified names.
- Generate a new server-side correlation ID per HTTP request, return it in `X-Correlation-Id`, and attach it to structured application outcome logs using request-scoped context. Do not trust arbitrary client-supplied IDs. Clear logging context in a `finally` block to prevent leakage across reused threads.
- Record one bounded booking outcome after the transactional service call returns or throws, so a new confirmation is counted only after commit. Distinguish committed creation, replay, capacity conflict, key conflict, validation errors, temporary database failures and unexpected errors. Review the controller, exception mapping and transaction boundaries to ensure each POST contributes at most one outcome. Introduce an internal outcome result if needed without changing the response contract.
- Use request timing metrics supplied by the HTTP instrumentation and outcome counters with fixed labels. Avoid labels derived from IDs, keys, VINs, customer data, raw URLs or error messages. Do not claim lock-wait duration unless measured; classify recognized timeout failures instead.
- Expose only the required local Actuator metrics endpoint, document how to inspect it and restrict or disable it in production. This unauthenticated exercise is not suitable for public deployment. No Prometheus server or distributed collector is required.
- Capture only intentionally constructed structured fields; avoid logging raw request bodies, personal details and idempotency keys. Ensure unexpected exception logging does not inadvertently print SQL parameters containing keys or request data.

## Risks / Trade-offs

- [Accuracy] Logging inside the transaction could count a rolled-back insert as a success → emit final outcome only after commit or rollback.
- [Privacy] Default framework errors or raw SQL exceptions can leak request data → verify actual emitted logs and return generic errors.
- [Scope] Metrics endpoint exposes internal information → local-only use, document production restrictions and avoid claiming access control exists.
- [Instrumentation] Middleware errors and invalid requests can bypass naive counters → test each expected path and prevent double counting.

## Migration Plan

Add dependencies and configuration without modifying database schema or existing records. Revert the instrumentation and configuration if necessary; booking data is unaffected. Document new local endpoint and its exposure limits.
