# Service Scheduler

Backend booking and retrieval are implemented. Observability and submission work remain in progress.

## Local setup

Requires Java 21 and Docker Desktop with Compose. Set `JAVA_HOME` to a Java 21 JDK, then from the repository root:

```powershell
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

Stop the application with Ctrl+C and stop PostgreSQL with `docker compose down`. The database volume remains intact. The local credentials are for development only. Override `DB_URL`, `DB_USER`, and `DB_PASSWORD` for another database.

## Sample data and tests

Seed data includes customer `11111111-1111-4111-8111-111111111111`, vehicle `22222222-2222-4222-8222-222222222222`, dealership `33333333-3333-4333-8333-333333333333`, service `44444444-4444-4444-8444-444444444444`, technician `55555555-5555-4555-8555-555555555555`, and bay `66666666-6666-4666-8666-666666666666`. The 60-minute service has a matching technician qualification. Flyway runs the seed migration once; later startups do not overwrite data.

Run `.\mvnw.cmd test` with Docker running. Tests start an isolated PostgreSQL container; they do not use or delete the Compose database.

## Verification performed

On this development machine, `docker compose up -d --wait`, `.\mvnw.cmd -B -DskipTests package`, `.\mvnw.cmd spring-boot:run`, and `.\mvnw.cmd -q test` were run with Java 21. The integration suite exercised migrations, seed data, constraints and repeated migration against PostgreSQL 17.7 in Testcontainers. A separate Compose database restart preserved a committed appointment and idempotency record; the temporary verification records were then removed. Booking API, allocation and idempotency processing are not implemented in this foundation.

## Booking API

The service requires a client-generated UUID `Idempotency-Key` for each new booking. Reuse the same key and request when retrying an uncertain response. Successful results are retained for the lifetime of the exercise data; failed attempts are not retained. Do not expose this unauthenticated service publicly.

With the application running, submit a future request (change the date if necessary):

```powershell
$booking = @{
    customerId = '11111111-1111-4111-8111-111111111111'
    vehicleId = '22222222-2222-4222-8222-222222222222'
    dealershipId = '33333333-3333-4333-8333-333333333333'
    serviceTypeId = '44444444-4444-4444-8444-444444444444'
    startTime = '2098-01-10T09:00:00+07:00'
} | ConvertTo-Json
$headers = @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$created = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/appointments' -Headers $headers -ContentType 'application/json' -Body $booking
$replayed = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/appointments' -Headers $headers -ContentType 'application/json' -Body $booking
$created.id -eq $replayed.id
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/appointments/$($created.id)"
```

A successful retry returns `201`, the same appointment Location, and its current representation. The JSON body is not guaranteed to be identical to the original response. Changing booking details under a previously successful key returns `409`. A temporary lock-wait failure returns `503`; retry using the same key. Timestamps require an explicit offset and at most microsecond precision. See [API contract](docs/api-contract.md) for details.

## Idempotency verification

The full suite was run with `.\mvnw.cmd -q test` on Java 21: 13 API integration tests and 4 schema tests passed against PostgreSQL 17.7. These include concurrent same-key claims, a lock timeout followed by retry, and rollback after appointment insertion. The documented create, replay and retrieval example was also run against the local Compose database; its temporary records were removed.

After changing the replay contract to return the current appointment representation, the PostgreSQL integration suite was rerun, including a test that changes the appointment and verifies the retry returns its updated representation.

## Observability

The service emits JSON console events named `booking.completed` with a server-generated `correlationId`, outcome and duration. Each response includes `X-Correlation-Id`; a retry gets a new ID. Events do not intentionally include raw request bodies, personal details or idempotency keys.

After running a booking request from the example above, send the same booking with a new idempotency key to demonstrate a capacity conflict when no other resource pair is available. Inspect the console for `created` and `capacity_conflict`, then inspect local metrics:

```powershell
Invoke-RestMethod 'http://localhost:8080/actuator/metrics/scheduler.booking.outcomes'
Invoke-RestMethod 'http://localhost:8080/actuator/metrics/http.server.requests'
```

Booking outcome labels include `created`, `replay`, `capacity_conflict`, `key_conflict`, `invalid_request`, `temporary_failure` and `unexpected_error`. Counters are process-local and reset on restart. HTTP timers provide request counts and latency. The Actuator health and metrics endpoints are exposed without authentication in this development setup; restrict or disable access in production. Distributed tracing, dashboards and a metrics backend are not configured.

Verification: the PostgreSQL integration suite checks correlation, outcome classification, metrics, and rollback handling. The local demonstration produced one successful booking and one conflict with corresponding JSON events and metric counts; its temporary database records were removed.
The verification command was `.\mvnw.cmd -q test` using Java 21: 15 booking API integration tests and 4 schema integration tests passed against PostgreSQL 17.7. OpenSpec strict validation also passed.
