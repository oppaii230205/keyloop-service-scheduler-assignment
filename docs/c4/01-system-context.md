# C4 Level 1 — System Context

## Purpose and boundary

The Service Scheduler receives a booking request and confirms it only when a qualified technician and a service bay are available for the entire service. It provides a reliable booking outcome and a record of a confirmed appointment.

```mermaid
flowchart LR
    Customer["Customer<br/>Wants a vehicle service"]
    Staff["Dealership staff<br/>Books on a customer's behalf"]
    Client["Booking client<br/>Future website, app, or staff tool"]
    Scheduler["Service Scheduler<br/>Confirms appointments when a qualified technician and bay are available"]
    Customer -->|Requests a service| Client
    Staff -->|Requests a service for a customer| Client
    Client -->|Submits bookings and retrieves appointments via REST| Scheduler
    Scheduler -->|Returns confirmations, details, or errors| Client
```

The scheduler is the system being designed. The booking client is a possible caller; for this assessment a test harness or documented HTTP requests is sufficient. Customer and staff interactions are plausible business contexts, not requirements for separate interfaces. No external dealership system is required for the initial implementation. Predefined seed data can provide customers, vehicles, dealerships, service types, technicians, and bays.

## Responsibilities and interaction

The client submits a customer, vehicle, dealership, service type, desired start time, and an idempotency key. The scheduler validates the request, determines whether the service can be accommodated, and persists the confirmed appointment with its assigned technician and bay. The proposed API also permits retrieval of a confirmed appointment by ID.

```mermaid
sequenceDiagram
    actor User as Customer or dealership staff
    participant Client as Booking client
    participant Scheduler as Service Scheduler
    User->>Client: Request service for a vehicle and time
    Client->>Scheduler: Submit booking request and idempotency key
    alt Booking can be confirmed
        Scheduler-->>Client: Confirmed appointment and identifier
        Client-->>User: Show confirmation
    else Resources are unavailable
        Scheduler-->>Client: Booking cannot be confirmed
        Client-->>User: Show unavailable outcome
    else Request is invalid or cannot be processed
        Scheduler-->>Client: Appropriate error
        Client-->>User: Show the outcome
    end
```

A confirmed response means the appointment has been saved and both resources reserved for the full service period under the simplified availability rules. The caller does not need to select the technician or bay; the proposed scheduler selects eligible resources.

## Retry after a lost response

The client reuses the same idempotency key for a retry of the same request. A successful booking is returned again rather than creating another appointment. Reusing the key with different request details is rejected. The current proposal retains successful results, not validation or capacity failures.

```mermaid
sequenceDiagram
    participant Client as Booking client
    participant Scheduler as Service Scheduler
    Client->>Scheduler: Book 9:00, key K
    Note over Scheduler: Booking confirmed and saved
    Scheduler--xClient: Response lost
    Client->>Scheduler: Retry same request, key K
    Scheduler-->>Client: Return original confirmation
```

## Scope and assumptions

Inside the boundary: validate requests and relationships; determine duration and resource eligibility; prevent conflicting confirmed bookings; persist and retrieve appointments; and support retry-safe booking.

Outside the initial scope: a complete user interface, external dealership integrations, working hours, leave, holidays, bay-specific equipment, cancellation, rescheduling, alternative-time suggestions, and production authentication and authorization. The last of these is essential for a real deployment but is not implemented merely by identifying a customer in a request.

The agreed simplified model treats resources as available unless an existing appointment overlaps; it permits back-to-back appointments. A future client or staff workflow is context, not an additional deliverable.
