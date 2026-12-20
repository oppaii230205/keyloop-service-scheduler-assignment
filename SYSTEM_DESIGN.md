# Service Scheduler — system design proposal

Status: **Design agreed in principle; implementation and verification pending**. Scenario A, backend implementation. This document distinguishes the assessment requirements from proposed assumptions and implementation decisions. No application has been implemented or tested yet.

## 1. Purpose and scope

A dealership needs to confirm vehicle service appointments only when it can reserve both a service bay and a qualified technician for the entire service. The backend exposes a REST API and stores confirmed appointments durably. A documented HTTP client or curl examples will act as the client; a production UI is outside this implementation.

The assessment requires a request for a vehicle, service type, dealership and desired time; an availability check for a bay and qualified technician covering the complete service duration; and a persisted appointment associating customer, vehicle, technician and bay. It also requires a design, observability strategy, tests, README and an honest AI collaboration account.

## 2. Agreed assumptions

1. The request supplies customer, vehicle, dealership, service type and start time. Seed data establishes valid relationships, including vehicle ownership. A vehicle must belong to the customer.
2. A service type has a positive fixed duration and a required qualification. Technicians have qualifications and belong to one dealership. Bays belong to one dealership and all bays can serve all supported services.
3. A resource is available unless it has an overlapping confirmed appointment. Working hours, leave, maintenance, holidays and capacity buffers are not modeled. This is a deliberately simplified availability definition, not a claim about real workshops.
4. Times are explicit UTC offsets on input, stored as instants, and returned in UTC. Requests must be in the future. Intervals are half-open [start, end): a booking ending at 10:00 does not conflict with one starting at 10:00.
5. One technician and one bay are allocated for the full appointment. Select available resources deterministically by ID. No availability holds, cancellation, rescheduling, alternative-time suggestions or notifications are included.
6. Booking requests require a client-generated idempotency key. Retries with the same key and same normalized request return the original successful response; reuse with a different request returns a conflict. The precise retention policy and failure behavior are proposed below.

## 3. Context and architecture

```mermaid
flowchart LR
    C[API client / curl] -->|HTTP JSON| API[REST API\nvalidation and error mapping]
    API --> S[Booking service\nallocation and transaction]
    S --> DB[(PostgreSQL\nreference data and appointments)]
    API --> O[Structured logs and metrics]
    S --> O
```

- **API:** validates request shape, parses timestamps, exposes the contract and maps domain outcomes to HTTP responses.
- **Booking service:** checks relationships and eligibility, calculates duration, selects resources, and coordinates atomic reservation.
- **PostgreSQL:** stores reference data and appointments; transactions coordinate concurrent booking attempts.
- **Observability:** structured application logs and basic request/booking metrics; correlation IDs link events. Avoid customer details in logs.

A single deployable service is appropriate for this bounded exercise. It avoids network boundaries between tightly coupled booking operations. PostgreSQL provides durable storage and transactional locking. A containerized database makes local setup reproducible; Java and Spring Boot are the selected application stack, matching the candidate's preference. Spring transaction management and PostgreSQL provide the booking transaction; the exact library versions and persistence approach will be selected during implementation. OpenAPI and example requests will make the backend easy to evaluate.

## 4. Data and API proposal

Reference entities: Customer; Vehicle (owner); Dealership; ServiceType (duration, required qualification); Technician (dealership, qualifications); ServiceBay (dealership). Appointment records customer, vehicle, dealership, service type, technician, bay, start and end. Foreign keys and sensible database constraints protect referential integrity and positive durations. Appointment duration is captured at booking time, so later service configuration changes do not rewrite history.

Proposed endpoints:

- `POST /api/v1/appointments`: accepts customerId, vehicleId, dealershipId, serviceTypeId, and startTime, plus an `Idempotency-Key` header. On success return `201 Created`, a Location header and the confirmed appointment.
- `GET /api/v1/appointments/{id}`: returns the persisted appointment or `404`.
- Minimal read-only reference-data endpoints or documented seed IDs enable the reviewer to construct requests. Their exact shape remains to be finalized.

Malformed input receives `400`; unknown referenced entities receive `404`; invalid business relationships or a past start receive `422`; lack of eligible available capacity receives `409`. Error bodies should have a stable code and a clear message. The precise contract is proposed, not required by the brief.

## 5. Booking flow and correctness

1. Parse and validate input; begin a database transaction.
2. Claim or inspect the idempotency key, then lock the dealership row using `SELECT ... FOR UPDATE`. Under PostgreSQL's READ COMMITTED isolation, all booking writers for that dealership take this lock **before** reading availability and keep it until commit or rollback.
3. Within the transaction, read and validate customer, vehicle, dealership and service configuration. Compute the end instant from the service duration.
4. Find a bay and a qualified technician belonging to that dealership that have no overlapping confirmed appointments. Two intervals overlap when `existing.start < requested.end AND requested.start < existing.end`.
5. If either resource is missing, roll back and return a capacity conflict. Otherwise insert the appointment and successful idempotency result and commit; return confirmation only after commit.

The dealership lock serializes booking decisions at one dealership. Once the first transaction commits, the next checks availability against the committed record. Different dealerships can book concurrently. This is simple and correct **only if every path that creates or changes reservations obeys the same locking protocol** and resource assignments are dealership-scoped. Future cancellation, rescheduling, administrative writes or direct database changes must respect the invariant too. Resource-level locks could improve concurrency but increase complexity. PostgreSQL exclusion constraints provide defense in depth for technician and bay overlaps.

Trade-off: a busy dealership's bookings queue behind one lock. Keep transactions short, index resource/time lookups, set sensible database timeouts, and measure contention before moving to finer-grained locking. No external calls occur inside the transaction. If the database fails, do not report confirmation. A client can safely retry after an uncertain response using the same idempotency key.

### Retry-safe booking proposal

Require a client-generated UUID `Idempotency-Key`. Scope it to the booking endpoint in this single-tenant exercise; a production multi-tenant system must include tenant identity in the scope. Store the key, a canonical request fingerprint, and the successful response status and body in PostgreSQL, with a unique constraint on the scoped key. Normalize the timestamp to an instant before fingerprinting. Do not hash raw JSON, whose field order may vary.

Claim the key inside the same transaction as the booking. Concurrent identical requests contend on its unique database key; after the first commits, the other reads and replays the stored response. If the first transaction rolls back, a subsequent attempt may claim the key. A matching key with a different fingerprint returns `409`. The appointment and replay record commit atomically, so a response lost after commit can be recovered. Validation failures and capacity conflicts are not retained in this proposal; a later retry can produce a different result if availability changes. Successful keys are retained for the lifetime of this exercise's data. Production retention and cleanup must be explicit, since expiry weakens retry guarantees. Limit key length and never log its raw value.

## 6. Reliability, performance and observability

- **Reliability:** transaction rollback prevents partial bookings. Database foreign keys and constraints enforce basic data integrity. Return a clear error on storage failure; do not expose internal database details.
- **Performance and scalability:** index appointments by dealership/resource and time as appropriate, validate with query plans and realistic data if volume warrants it. Scale stateless API instances horizontally while the shared database coordinates booking. The dealership lock limits throughput per dealership.
- **Maintainability:** keep request mapping, domain rules and persistence concerns separate; migrations and repeatable seed data belong in the repository. Avoid extra services or infrastructure without a demonstrated need.
- **Observability:** structured logs contain request/correlation ID, operation, outcome, duration and safe identifiers where needed, avoiding names, contact details and raw request bodies. Metrics should cover request counts and latency, booking successes/conflicts, errors and lock wait times where measurable. Propagate a trace ID; distributed tracing infrastructure is a future deployment option, not a claim that it is implemented.
- **Security boundary:** validate inputs and use parameterized queries. Authentication, authorization, tenant isolation, retention and production secret management are required for a real deployment but are outside this exercise unless explicitly added. Do not expose this unauthenticated prototype to public traffic.

## 7. Verification plan

- Unit tests for overlap boundaries, service duration, qualification and request validation.
- Integration tests against real PostgreSQL for durable persistence, correct dealership scoping, resource selection, and rollback when either resource is unavailable.
- Idempotency integration tests: replay after success, same key with changed request, simultaneous same-key requests, and rollback followed by retry; verify only one appointment exists and replayed response matches.
- Concurrent integration test: issue simultaneous overlapping requests against a dealership with one eligible technician and one bay; assert exactly one succeeds and no conflicting appointments exist. Also verify a conflict involving either resource independently.
- Exercise the documented setup, migrations, seed data and API examples from a clean environment. Record actual commands and results in the README when implemented.

These are planned checks, not completed results. Broader production concerns, such as load tests and disaster recovery, remain future work.

## 8. GenAI collaboration in design

The candidate selected Scenario A and the backend after discussing the dealership workflow and scenario trade-offs with an AI assistant. The assistant examined the supplied brief, explained the business workflow, and drafted this proposed design, including assumptions and concurrency trade-offs. The candidate reviewed the proposal, accepted the simplified availability rules and dealership-level locking, selected Java and Spring Boot, requested retry-safe booking, and agreed to exclusion constraints as a safeguard. Subsequent verification, corrections and implementation evidence should be recorded as they actually occur; this document does not claim that design or code has already been validated.

## 9. Detailed design references

- [C4 context](docs/c4/01-system-context.md), [container](docs/c4/02-container.md), and [components](docs/c4/03-component.md).
- [API contract](docs/api-contract.md), [database schema](docs/database-schema.md), and [transaction and idempotency](docs/transaction-and-idempotency.md).

The detailed documents record our current design decisions. Exact framework versions, persistence approach, timeout values and implementation verification remain to be settled.
