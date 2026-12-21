# C4 Level 2 — Container Design

## System boundary

A C4 container is a separately runnable application or data store, not necessarily a Docker container. The booking client is outside the scheduler's boundary; curl, an HTTP client, or a test harness is sufficient for the assessment.

```mermaid
flowchart LR
    Client["Booking client<br/>HTTP client or future application"]
    subgraph System["Service Scheduler"]
        App["Spring Boot application<br/>REST API and booking rules"]
        DB[("PostgreSQL<br/>Booking and reference data")]
        App -->|"SQL reads and writes in transactions"| DB
    end
    Client -->|"HTTP / JSON requests"| App
    App -->|"JSON responses"| Client
```

## Containers

### Spring Boot application

Exposes the REST API; validates input and business relationships; calculates service duration and selects eligible resources; coordinates booking and idempotency in a database transaction; maps failures to useful responses; and emits structured logs and metrics. Application instances are stateless between requests: confirmed appointments and idempotency results do not live only in process memory.

### PostgreSQL

Persists customers, vehicles, dealerships, service types, qualifications, technicians, bays, confirmed appointments and successful idempotency results. Foreign keys, uniqueness and other constraints enforce basic integrity. Transactions and locks coordinate competing booking requests. Repeatable seed data supports the demonstration without an administrative UI.

## Booking interaction

```mermaid
sequenceDiagram
    participant Client as Booking client
    participant App as Spring Boot application
    participant DB as PostgreSQL
    Client->>App: Submit booking and idempotency key
    App->>App: Validate request format
    App->>DB: Begin transaction and claim or inspect key
    alt Existing success with matching request
        DB-->>App: Stored appointment ID
        App->>DB: End transaction
        App-->>Client: Return current appointment
    else New booking attempt
        App->>DB: Lock dealership row
        App->>DB: Validate data and check resource availability
        alt Bay and qualified technician available
            App->>DB: Save appointment and replay record
            App->>DB: Commit transaction
            App-->>Client: Return confirmation
        else Unavailable or invalid
            App->>DB: Roll back transaction
            App-->>Client: Return appropriate outcome
        end
    end
```

A reused key with a different request is rejected. A successful appointment and its replay record must commit atomically. Validation failures and capacity conflicts are not retained. PostgreSQL integration tests exercise concurrent booking and key claims, rollback, and timeout behavior; see the [README](../../README.md#run-the-tests) for the latest results.

## Dealership-level locking

Under PostgreSQL READ COMMITTED, every reservation writer must lock the relevant dealership row before checking availability and retain the lock until commit or rollback. Subsequent availability queries can then see the prior lock holder's committed appointment. Booking transactions for the same dealership serialize; different dealerships can proceed independently. A writer bypassing the protocol is not protected by it.

Technicians and bays belong to a dealership. The system prevents overlapping confirmed bookings for those resources; preventing overlapping bookings for the same vehicle at different dealerships is outside the agreed scope. PostgreSQL exclusion constraints provide defense in depth for technician and bay overlap.

## Trade-offs

- One application is easy to run and review; all functionality deploys together. Separate services are not justified by the current scope.
- PostgreSQL provides durable storage, integrity and coordination in one dependency. Its availability and performance affect booking.
- Dealership-level locking is straightforward to reason about but serializes unrelated bookings at a busy dealership. Resource-level locking could increase concurrency, at the cost of candidate rechecks, lock ordering, contention handling and additional tests.
- Transactional idempotency prevents duplicate successful operations after a lost response. Retaining successful keys for the exercise's data lifetime consumes storage; production retention and expiry semantics require a separate policy.
- Seed data keeps the deliverable focused; there is no configuration UI.

Local deployment may use containers, but this is a deployment choice rather than the meaning of a C4 container. Production authentication and authorization, integration with dealership systems, cancellation, rescheduling and alternative suggestions remain outside the initial scope.
