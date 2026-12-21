# System Design: Unified Service Scheduler

**Scenario A — Ownership | Backend service | Nguyen Hung Thinh**

This document presents the design for the Keyloop technical assessment. The design is agreed in principle; implementation and verification are still to follow. Detailed API, schema, transaction, and C4 documents are linked at the end.

## 1. Problem and scope

A dealership needs to confirm a service appointment only when it has both a suitable service bay and a qualified technician available for the entire job. For example, a 60-minute service requested at 09:00 needs both resources from 09:00 to 10:00. A confirmation must persist the customer, vehicle, technician, and bay associated with the booking.

I chose to implement the **backend**: a REST API backed by a persistent database. A simple HTTP client or documented requests will stand in for the frontend. The system selects the technician and bay; the caller does not need to choose them.

### Assumptions

| Area | Decision |
| --- | --- |
| Customer and vehicle | A vehicle has one current owner, and the booking customer must be that owner. |
| Services and technicians | Each service has a fixed positive duration and requires one qualification. A technician can hold several qualifications and belongs to one dealership. |
| Bays | Each bay belongs to one dealership. All bays are suitable for all supported services. |
| Availability | A resource is available unless an existing confirmed appointment overlaps. Working hours, leave, holidays, maintenance, and preparation buffers are not modeled. |
| Time | The request includes an offset and the API returns UTC. A new booking must start in the future. Intervals are half-open: `[09:00, 10:00)` and `[10:00, 11:00)` can use the same resources. |
| Allocation | One qualified technician and one bay are reserved for the full service. The service selects eligible resources deterministically by ID. |
| Reference data | Customers, vehicles, services, dealerships, technicians, qualifications, and bays are provided as seed data and are not edited concurrently during this exercise. |

Cancellation, rescheduling, suggested alternatives, notifications, and external dealership integrations are outside the initial scope. The system does not prevent a vehicle from having overlapping appointments at different dealerships. Authentication and authorization would be needed for a production deployment; they are not part of this exercise.

## 2. Architecture

```mermaid
flowchart LR
    Client["Booking client<br/>HTTP examples or future application"]
    subgraph Scheduler["Service Scheduler"]
        App["Spring Boot application<br/>REST API and booking workflow"]
        DB[("PostgreSQL<br/>Reference data and bookings")]
        App -->|"SQL and transactions"| DB
    end
    Client -->|"Booking requests and retrieval"| App
    App -->|"Confirmations and errors"| Client
```

The booking client could eventually be a customer website or a dealership staff tool. For the assessment, it is represented by a test harness or documented HTTP requests.

| Component | Responsibility |
| --- | --- |
| **Appointment API** | Accept and validate HTTP input, return appointment details, and translate outcomes to consistent responses. |
| **Booking service** | Coordinate the transaction, validate business relationships, and confirm a booking only after it commits. |
| **Resource allocator** | Select a qualified technician and a bay at the requested dealership that are free for the full service period. |
| **Idempotency component** | Recognize retries, replay a successful result, and reject a successful key reused for different details. |
| **Persistence layer** | Read reference data, perform availability queries, lock the dealership, and persist the appointment and replay result. |
| **PostgreSQL** | Store data durably and enforce referential integrity, transaction boundaries, and resource overlap constraints. |

These are logical responsibilities inside one Spring Boot application, not separate deployed services. The [C4 component design](docs/c4/03-component.md) shows the internal relationships in more detail.

### Technology choices

| Technology | Why it fits |
| --- | --- |
| **Java and Spring Boot** | A familiar backend stack for a maintainable REST service, validation, and transaction management. |
| **PostgreSQL** | Provides durable relational storage, foreign keys, transactions, row locking, and range-based exclusion constraints. |
| **HTTP client and documented examples** | Give the reviewer a simple way to exercise the API without building a full frontend. |
| **Database migrations and repeatable seed data** | Make schema setup and the demonstration reproducible. The exact migration tool and library versions will be chosen during implementation. |

A single application keeps the booking transaction easy to understand and deploy. A containerized database is a possible local setup; the final development setup will be documented after it has been verified.

## 3. Booking flow

```mermaid
sequenceDiagram
    participant Client as Booking client
    participant App as Spring Boot application
    participant DB as PostgreSQL

    Client->>App: Request booking with idempotency key
    App->>App: Validate request format
    App->>DB: Begin transaction and claim key
    App->>DB: Lock dealership row
    App->>DB: Validate data and find available resources
    alt Qualified technician and bay available
        App->>DB: Save appointment and replay result
        App->>DB: Commit transaction
        App-->>Client: Return confirmed appointment
    else Booking cannot be confirmed
        App->>DB: Roll back transaction
        App-->>Client: Return appropriate error
    end
```

For a new request, the service validates the customer, vehicle, dealership, and service type, calculates the end time, and finds both resources. An existing appointment overlaps the requested interval when `existing.start < requested.end` **and** `requested.start < existing.end`. If either resource is unavailable, the transaction rolls back. A successful response is returned only after the appointment and its idempotency result commit together.

The diagram shows the normal new-request path. A matching successful idempotency key is replayed before time-dependent validation, while a key reused with different booking details is rejected.

### Preventing double bookings

Each booking transaction locks the dealership row with `SELECT ... FOR UPDATE` before checking availability, and keeps that lock until commit or rollback. Under PostgreSQL `READ COMMITTED`, the next transaction waiting for that dealership checks availability after the previous transaction completes. This coordination works only if every reservation writer follows the same locking protocol.

The trade-off is that two unrelated bookings at the same dealership also wait for one another. Different dealerships can proceed independently. This is a reasonable starting point for the assessment: it makes the main correctness rule easy to follow and test. If measured contention becomes a problem, resource-level locking could allow more concurrency but would require more complex selection, rechecks, and lock ordering.

PostgreSQL exclusion constraints also reject overlapping appointments for the same technician or the same bay. They protect stored data if a write bypasses the normal locking protocol.

### Safe retries

A client sends a UUID `Idempotency-Key` for each intended booking operation. If a response is lost after commit, retrying the same request with the same key returns `201`, the same appointment `Location`, and the appointment’s current representation; it does not guarantee the original JSON body. Reusing a committed key with different normalized booking details returns a conflict. Equivalent timestamp offsets are compared as the same instant.

The key is claimed inside the booking transaction. A unique constraint coordinates concurrent requests using the same key: the second insert waits for the first transaction, then either reads the committed result or claims the key if the first transaction rolled back. Successful results are kept for the lifetime of the exercise data. Failed attempts are not retained, so a later retry is evaluated again. A production system would need an explicit retention policy.

## 4. Data and API

### Database schema

```mermaid
erDiagram
    CUSTOMER ||--o{ VEHICLE : owns
    CUSTOMER ||--o{ APPOINTMENT : books
    VEHICLE ||--o{ APPOINTMENT : has
    DEALERSHIP ||--o{ TECHNICIAN : has
    DEALERSHIP ||--o{ SERVICE_BAY : has
    DEALERSHIP ||--o{ APPOINTMENT : hosts
    QUALIFICATION ||--o{ SERVICE_TYPE : required_by
    TECHNICIAN ||--o{ TECHNICIAN_QUALIFICATION : has
    QUALIFICATION ||--o{ TECHNICIAN_QUALIFICATION : held_by
    SERVICE_TYPE ||--o{ APPOINTMENT : describes
    TECHNICIAN ||--o{ APPOINTMENT : assigned_to
    SERVICE_BAY ||--o{ APPOINTMENT : assigned_to
    APPOINTMENT ||--o| IDEMPOTENCY_RECORD : associated_with
```

| Table | Key data and role |
| --- | --- |
| `customer` | ID and name. |
| `vehicle` | ID, customer ID, and unique VIN. Each vehicle has one current owner. |
| `dealership` | ID and name. Its row is also the coordination point for booking. |
| `technician` | ID, dealership ID, and name. |
| `service_bay` | ID, dealership ID, and name. |
| `qualification` | ID and unique name identifying a technician skill. |
| `technician_qualification` | Technician and qualification IDs. Their combination is unique. |
| `service_type` | ID, name, positive duration, and required qualification ID. |
| `appointment` | ID, customer, vehicle, dealership, service type, technician and bay IDs, plus start, end, and creation time. |
| `idempotency_record` | Key, normalized request fingerprint, appointment ID, and creation time. |

An appointment stores both start and end, preserving the booked interval if the service duration changes later. The idempotency claim is initially incomplete within its transaction; it is completed before a successful commit and rolled back if booking fails.

Foreign keys and composite foreign keys protect the customer-vehicle and dealership-resource relationships. Check constraints require positive durations and valid appointment periods. Qualification is checked by the booking workflow.

| Endpoint | Purpose | Main outcomes |
| --- | --- | --- |
| `POST /api/v1/appointments` | Request a booking with customer, vehicle, dealership, service type, start time, and idempotency key. | `201` confirmed, `400` malformed input, `404` missing record, `422` invalid business data, `409` capacity or key conflict. |
| `GET /api/v1/appointments/{id}` | Retrieve a persisted appointment. | `200` found or `404` not found. |

Errors use a stable code and a readable message. A temporary database or lock-wait failure can return `503`; the client should retry the same operation with the same key. Unexpected failures must not expose database internals or be mislabeled as capacity conflicts. The [API contract](docs/api-contract.md) contains example requests and responses, and the [schema](docs/database-schema.md) describes the tables and constraints.

## 5. Quality and observability

| Concern | Design approach |
| --- | --- |
| **Reliability** | Keep key claim, appointment, and successful replay result in one transaction. Roll back unsuccessful attempts and do not confirm before commit. A same-key retry resolves an uncertain response. |
| **Performance and scalability** | Keep transactions short, avoid external calls while holding locks, and index allocation queries based on measured query plans. Stateless application instances can share PostgreSQL, while per-dealership locking limits concurrency within a busy dealership. |
| **Maintainability** | Separate HTTP mapping, booking coordination, allocation, and persistence concerns. Use migrations and seed data; keep the initial deployment as one service. |

Database outages and lock timeouts must not result in a false confirmation. If the connection is lost around commit, the result can be uncertain; the client can retry using the same key. Production authentication, authorization, tenant isolation, secret management, backup, and retention require further design before public deployment.

### Observability strategy

The aim is to investigate an individual booking, distinguish normal capacity conflicts from system failures, and notice slow operations. The planned signals are:

- **Structured logs:** record a request correlation ID, operation, outcome, and duration. Record safe diagnostic context for unexpected failures without returning internal details to callers. Do not log customer names, contact details, VINs, raw request bodies, or raw idempotency keys.
- **Metrics:** track request counts and latency, booking successes and capacity conflicts, idempotency replays and key conflicts, and unexpected or database and lock-wait failures where measurable. Use bounded labels such as operation and outcome; do not use customer, appointment, or key values as metric labels.
- **Correlation and tracing:** attach a correlation ID to the events for one HTTP request. A retry has its own request ID. Distributed tracing across services and a tracing backend are future options; they are not required for this single-service exercise.

During implementation I will document how to inspect the signals locally and demonstrate a successful booking and a capacity conflict in the logs or metrics. I will verify the distinction between expected conflicts and unexpected failures, and report only telemetry that is actually implemented and checked.

### Verification plan

The following checks are planned, not yet completed:

- Unit tests for duration, time boundaries, qualification, validation, and request normalization.
- PostgreSQL integration tests for persistence, relationship constraints, each overlap constraint, and transaction rollback.
- Controlled concurrent requests: one eligible resource pair permits only one overlapping booking; two eligible pairs permit both requests to succeed with different resources.
- Idempotency tests for replay, changed request under the same key, concurrent identical requests, and retry after rollback.
- An end-to-end run using the documented setup and example requests, including a restart to verify persistence.

## 6. How I used GenAI during design

I used an AI assistant as a collaborator to explore the problem and document decisions, while keeping ownership of the scope and the reasoning. I first asked it to analyze the assessment and explain Keyloop's dealership context and all four scenarios. I then chose Scenario A and the backend to demonstrate the skills I wanted to discuss in an interview.

I asked for a business workflow before designing the system, then worked through the C4 context, container, and component views. Where the brief was ambiguous, I reviewed the suggested assumptions and chose the simplified availability model, one vehicle owner, and one required qualification per service. I selected Java and Spring Boot and kept cancellation, rescheduling, and alternative-time suggestions outside the initial scope.

I used follow-up questions to challenge the design rather than accept the first answer. For example, I asked how resource-level locking compared with dealership-level locking, then chose the latter for its simpler correctness model. I also questioned whether idempotency was necessary if a booking already occupied resources. The discussion identified a concrete counterexample: a retry could allocate a second technician and bay if the dealership still had capacity. I chose to retain idempotency and asked how PostgreSQL coordinates two simultaneous claims for the same key.

I also pointed out a Mermaid diagram that did not render. The assistant identified a semicolon in a sequence message as the likely syntax issue, provided a corrected version, and updated the repository after I requested it. This reinforced the need to check AI-generated artifacts rather than assume they work.

The design and its supporting documents record these decisions. Database concurrency behavior, API behavior, and implementation quality remain to be validated with the tests above; I do not claim those tests have already passed. I will review the resulting implementation and record actual verification and refinements in the README's AI collaboration narrative.

## 7. Supporting design documents

- [C4: system context](docs/c4/01-system-context.md), [container](docs/c4/02-container.md), and [components](docs/c4/03-component.md)
- [API contract and error examples](docs/api-contract.md)
- [Database schema and constraints](docs/database-schema.md)
- [Transaction, idempotency, and verification details](docs/transaction-and-idempotency.md)
