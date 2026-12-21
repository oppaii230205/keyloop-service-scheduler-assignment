# Service Scheduler

Foundation work in progress. Booking endpoints are not implemented yet.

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

## Interim booking API

This milestone is **not retry-safe**: idempotency keys and replay are not implemented yet. A retry after a lost response can create a second booking if more resources are available. Do not expose this unauthenticated service publicly. The final API contract in `docs/api-contract.md` describes the later idempotency change.

With the application running, submit a future service request (change the date if necessary):

```powershell
$booking = @{
    customerId = '11111111-1111-4111-8111-111111111111'
    vehicleId = '22222222-2222-4222-8222-222222222222'
    dealershipId = '33333333-3333-4333-8333-333333333333'
    serviceTypeId = '44444444-4444-4444-8444-444444444444'
    startTime = '2098-01-10T09:00:00+07:00'
} | ConvertTo-Json
$created = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/appointments' -ContentType 'application/json' -Body $booking
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/appointments/$($created.id)"
```

The create response is `201` and includes a `Location` header. A conflicting request returns `409`. Timestamps require an explicit offset and at most microsecond precision. Test the service with `.\mvnw.cmd test`; Docker must be running.

The interim booking change was verified with `.\mvnw.cmd -q test` on Java 21: 6 API integration tests and 4 schema integration tests passed against PostgreSQL 17.7. The API tests include controlled contention on a held dealership lock for one and two resource pairs and a forced database insertion failure. The example above was also run against the local Compose database; its temporary appointment was removed afterward.
