# Database schema and constraints

Status: proposed logical schema; migrations and database behavior must be implemented and tested. PostgreSQL is the source of durable booking and idempotency state. IDs are UUIDs; timestamps are `timestamptz`.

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

| Table | Columns and purpose |
| --- | --- |
| `customer` | `id` primary key, required `name` |
| `vehicle` | `id` primary key, required `customer_id` foreign key, required unique `vin`; one current owner |
| `dealership` | `id` primary key, required `name`; its row coordinates booking |
| `technician` | `id` primary key, required `dealership_id` foreign key and `name` |
| `service_bay` | `id` primary key, required `dealership_id` foreign key and `name` |
| `qualification` | `id` primary key, required unique `name` |
| `technician_qualification` | `(technician_id, qualification_id)` primary key and foreign keys |
| `service_type` | `id` primary key, required `name`, positive `duration_minutes`, required `required_qualification_id` foreign key |
| `appointment` | `id`, required customer, vehicle, dealership, service type, technician and bay IDs, `starts_at`, `ends_at`, `created_at` |
| `idempotency_record` | UUID `key` primary key, required `request_fingerprint`, nullable during transaction `appointment_id`, `response_status`, text `response_body`, and required `created_at` |

One qualification is required per service type. Seeded reference data is not modified concurrently during this exercise. Each technician and bay belongs to one dealership; all bays are suitable for all services. Working hours and leave are not modeled. Appointments represent confirmed bookings; cancellation and status management are deferred.

## Integrity

- Foreign keys protect referenced records. Composite foreign keys `(vehicle_id, customer_id)`, `(technician_id, dealership_id)` and `(service_bay_id, dealership_id)` reference corresponding unique pairs in the parent tables, ensuring the owner and dealership relationships match.
- Check `duration_minutes > 0` and `ends_at > starts_at`. The stored appointment end captures the booked duration even if service configuration changes later.
- Under the normal allocation flow the dealership row is locked before availability is read. PostgreSQL exclusion constraints independently prevent overlapping appointments for the same technician and for the same bay; use `tstzrange(starts_at, ends_at, '[)')` and `btree_gist` with non-null resource IDs and endpoints. Back-to-back appointments are permitted.
- Qualification eligibility is checked at booking time by the application. A vehicle's overlapping appointments across dealerships are not prohibited.
- Restrictive foreign keys protect booking history from accidental cascading deletion. Index the queries needed for allocation and inspect plans with representative data; exclusion constraints create their own indexes.

The unique key and transaction coordinate retries. A pending idempotency claim temporarily has nullable result columns; successful code must populate them before commit and failures must roll back. Ordinary non-null constraints alone cannot enforce this intermediate lifecycle. Store status and response body plus appointment ID so the Location header can be reconstructed. The key's scope is this single-tenant endpoint, and successful records are kept for the lifetime of exercise data.
