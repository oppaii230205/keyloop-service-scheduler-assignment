# C4 Level 3 — Spring Boot components

Status: agreed design direction, pending implementation and verification. The boxes describe logical responsibilities, not necessarily individual Java classes or deployable services.

```mermaid
flowchart LR
    Client["Booking client"]
    subgraph App["Spring Boot application"]
        API["Appointment API<br/>HTTP mapping and validation"]
        Booking["Booking service<br/>Transaction orchestration"]
        Rules["Booking rules<br/>Domain validation"]
        Idem["Idempotency component<br/>Claim and replay"]
        Alloc["Resource allocator<br/>Choose eligible resources"]
        Store["Persistence adapters<br/>Queries and writes"]
        API --> Booking
        Booking --> Rules
        Booking --> Idem
        Booking --> Alloc
        Booking --> Store
        Idem --> Store
        Alloc --> Store
    end
    Client -->|REST and JSON| API
    Store -->|SQL| DB[("PostgreSQL")]
```

- **Appointment API:** validates request shape and maps inputs, successful results and stable errors to HTTP. It does not own the transaction.
- **Booking service:** owns the transactional workflow, including key claim, dealership lock, validation, allocation, appointment and replay record. Success is returned only after commit.
- **Booking rules:** express service duration, vehicle ownership and time rules without HTTP dependencies. Eligibility is checked against qualification data.
- **Idempotency component:** claims a key, compares a canonical request fingerprint and returns a previously committed success or rejects mismatched reuse.
- **Resource allocator:** selects an available qualified technician and bay belonging to the dealership. Select deterministically by ID. Availability uses half-open intervals.
- **Persistence adapters:** execute SQL, including key claim, dealership lock and availability queries, inside the service transaction.

## Normal booking flow

```mermaid
sequenceDiagram
    participant API as Appointment API
    participant Service as Booking service
    participant DB as PostgreSQL
    API->>Service: Request booking with key
    Service->>DB: Begin transaction and claim key
    Service->>DB: Lock dealership
    Service->>DB: Validate data and select available resources
    alt Resources available
        Service->>DB: Insert appointment and save replay result
        Service->>DB: Commit transaction
        Service-->>API: Return confirmation
    else Invalid booking or no capacity
        Service->>DB: Roll back transaction
        Service-->>API: Return failure
    end
```

A matching successful key replays before time-dependent validation; a different request using a committed key is rejected. See [transaction and idempotency](../transaction-and-idempotency.md) for concurrency and failure behavior, [API contract](../api-contract.md), and [database schema](../database-schema.md). Observability spans components: log safe structured outcomes and durations, count successes, conflicts and errors, and correlate requests without logging raw keys or personal data. Propagation and distributed tracing infrastructure are future deployment considerations.
