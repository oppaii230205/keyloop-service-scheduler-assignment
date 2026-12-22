# Unified Service Scheduler

A backend service for **Scenario A** of the Keyloop technical assessment. It books a vehicle service only when a qualified technician and a service bay are available at the requested dealership for the entire service period. Confirmed appointments are persisted in PostgreSQL.

The API also supports retry-safe booking: a client can repeat a request with the same idempotency key after an uncertain response without creating another appointment. The frontend is represented by the HTTP examples below.

For the architecture, assumptions, data model, and trade-offs, see [System Design](SYSTEM_DESIGN.md). The [API contract](docs/api-contract.md) provides the full request, response, and error details.

## Technology

- Java 21, Spring Boot 4.1.4, and the Maven wrapper
- PostgreSQL 17.7, Flyway migrations, and Docker Compose
- JUnit and Testcontainers for integration tests against PostgreSQL
- Spring Boot Actuator and Micrometer for locally inspectable metrics

## Prerequisites

- Java 21 JDK, with `JAVA_HOME` pointing to it.
- Docker Desktop or another working Docker engine with Docker Compose. Docker must be running for the database and integration tests.
- Internet access on first run to download the Maven distribution, dependencies, and container images.

The examples use PowerShell on Windows. On macOS or Linux, use `./mvnw` instead of `.\mvnw.cmd`.

## Build and run

From the repository root, start PostgreSQL and wait until it is healthy:

```powershell
docker compose up -d --wait
```

Build the application:

```powershell
.\mvnw.cmd -DskipTests package
```

Start it in a terminal:

```powershell
.\mvnw.cmd spring-boot:run
```

The API listens on `http://localhost:8080`. Flyway applies the schema and seed migrations at startup. Local PostgreSQL is available on `localhost:55432`, with a Compose-managed volume that persists when the container stops. The credentials in the Compose configuration are for local development only; `DB_URL`, `DB_USER`, and `DB_PASSWORD` can override the application defaults.

Stop the application with `Ctrl+C` and the database with `docker compose down`. This does not delete the database volume. An existing database retains appointments between runs, so choose a different future time if a demo slot is already booked.

## Try the API

The seed data includes a customer, their vehicle, a dealership, an oil-change service lasting 60 minutes, one qualified technician, and one bay. The following PowerShell example creates an appointment and retrieves it. It uses a future UTC time; choose another time if the seeded resources are already booked.

```powershell
$booking = @{
    customerId = '11111111-1111-4111-8111-111111111111'
    vehicleId = '22222222-2222-4222-8222-222222222222'
    dealershipId = '33333333-3333-4333-8333-333333333333'
    serviceTypeId = '44444444-4444-4444-8444-444444444444'
    startTime = [DateTimeOffset]::UtcNow.AddDays(30).ToString('yyyy-MM-ddTHH:mm:00Z')
} | ConvertTo-Json
$headers = @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$created = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/appointments' -Headers $headers -ContentType 'application/json' -Body $booking
$created
Invoke-RestMethod -Uri "http://localhost:8080/api/v1/appointments/$($created.id)"
```

A successful `POST` returns `201 Created` with the assigned technician and bay. A `GET` of the appointment returns `200 OK`.

### Retry and conflict

Repeat the **same request with the same key** to retrieve the same appointment without creating another one:

```powershell
$retried = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/v1/appointments' -Headers $headers -ContentType 'application/json' -Body $booking
$retried.id -eq $created.id
```

The comparison should return `True`. A successful retry returns `201`, the same appointment location, and its **current representation**; the JSON body is not guaranteed to be identical to the original response. Reusing a successful key with different booking details returns `409`.

To demonstrate unavailable capacity, send the same booking with a **new key**. With the seeded single technician and bay, the overlapping request returns `409 CAPACITY_UNAVAILABLE`:

```powershell
$conflictHeaders = @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
try {
    Invoke-WebRequest -Method Post -Uri 'http://localhost:8080/api/v1/appointments' -Headers $conflictHeaders -ContentType 'application/json' -Body $booking
} catch {
    "HTTP $([int]$_.Exception.Response.StatusCode)"
}
```

A client should reuse the same key when retrying an uncertain operation. Successful keys are retained for the lifetime of the exercise data; failed attempts are not retained. A temporary lock-wait failure returns `503` and can be retried with the same key. Input timestamps require an explicit offset and no more than microsecond precision.

## Explore with Postman

Import the [Postman collection](postman/Keyloop-Service-Scheduler.postman_collection.json) to run booking, retry, validation, and observability cases. The [Postman guide](postman/README.md) explains request order, persistent test data, optional fixtures, and concurrency-test limitations.

The collection exercises the running API and PostgreSQL end to end: inspect the responses and **Test Results** in Postman as you run it. The main collection creates two persistent appointments. An optional collection covers additional cases using explicitly loaded fixture data. These sequential HTTP checks complement the automated concurrency and failure tests; they do not replace them.

## Run the tests

With Docker running:

```powershell
.\mvnw.cmd test
```

The integration tests start isolated PostgreSQL containers through Testcontainers; they do not use or delete the Compose development database. The suite covers schema constraints, booking and retrieval, qualification and interval rules, concurrent resource allocation, idempotency replay and contention, rollback, and observability. The latest recorded run passed **17 API integration tests and 4 schema tests** against PostgreSQL 17.7. A separate manual check verified persistence across a Compose database restart with its volume retained.

## Inspect observability signals

Start the application, then run the create, retry, and conflict examples above or the corresponding Postman requests. The metrics endpoints return aggregate measurements; use the application console to inspect an individual booking request.

### Booking outcome counters

Open the following URL in a browser or send a GET request in Postman:

```text
http://localhost:8080/actuator/metrics/scheduler.booking.outcomes
```

`measurements` reports the total `COUNT` across outcomes. `availableTags` lists outcomes observed so far; it does not show a separate count for each. Filter by a tag to inspect an individual outcome:

```text
http://localhost:8080/actuator/metrics/scheduler.booking.outcomes?tag=outcome:created
http://localhost:8080/actuator/metrics/scheduler.booking.outcomes?tag=outcome:replay
http://localhost:8080/actuator/metrics/scheduler.booking.outcomes?tag=outcome:capacity_conflict
```

For example, check the `replay` count, resend a successful booking with the same key and body, and check again: the count increases by one without creating a new appointment. Other possible outcomes are `key_conflict`, `invalid_request`, `temporary_failure`, and `unexpected_error`. A counter is created only after that outcome occurs, so a query for an unseen outcome may return `404`.

### HTTP request counts and latency

Inspect `http://localhost:8080/actuator/metrics/http.server.requests` for measurements across HTTP requests. `COUNT` is the number recorded, `TOTAL_TIME` is their combined duration in seconds, and `MAX` is the maximum duration in the timer's current measurement window. Divide `TOTAL_TIME` by `COUNT` for the average duration. The available tags list observed values, not individual counts.

Filter by multiple tags to narrow the results, for example:

```text
http://localhost:8080/actuator/metrics/http.server.requests?tag=method:POST&tag=uri:/api/v1/appointments&tag=status:201
http://localhost:8080/actuator/metrics/http.server.requests?tag=method:POST&tag=uri:/api/v1/appointments&tag=status:409
```

The URI tag uses route templates such as `/api/v1/appointments/{id}` to group requests rather than exposing individual IDs. Actuator requests are HTTP requests too, so inspecting metrics can itself affect subsequent HTTP counts.

### Follow a booking in the logs

After sending a booking request, copy its `X-Correlation-Id` response header and search for it in the terminal or IDE console where the application is running. The JSON `booking.completed` event includes that ID, the outcome, and `durationMs`. A retry has a new correlation ID because it is a separate request. The event does not deliberately include request bodies, customer details, VINs, or raw idempotency keys. Unexpected failures also emit a `request.failed` event with the correlation ID and exception type, without exception messages or stack traces.

Metrics are process-local and reset when the application restarts. Distributed tracing, dashboards, and an external metrics backend are not configured.

**Local-use boundary:** The API and Actuator health and metrics endpoints have no authentication in this exercise. Restrict or disable access before any production deployment.

## AI Collaboration Narrative

I used an AI assistant as a collaborator, while retaining responsibility for the requirements, decisions, and review. Before asking for code, I asked it to examine the assessment, explain the dealership domain, and compare the four scenarios. I chose Scenario A and the backend, then worked through the business workflow and C4 design before implementation. Where the brief was ambiguous, I chose and documented a simplified availability model rather than treating the assistant's assumptions as facts.

I directed the work through small OpenSpec changes: foundation, core booking, idempotency, and observability. Each change had a proposal, behavioral scenarios, design, and tasks to review before implementation. I asked the assistant to explain trade-offs and challenged decisions I did not yet understand. For example, I compared resource-level and dealership-level locking and chose the latter for its simpler correctness model. I also questioned whether idempotency was necessary when the original booking already reserved resources. A counterexample with a second available technician and bay showed that a retry could create another appointment, so I retained it.

I reviewed the generated code as well as the design. When the first booking implementation was difficult to read, I asked for a refactor; the assistant separated database queries from the booking service and reran the PostgreSQL suite. I later questioned why replay required a JSON string and a `BookingResult`. After comparing alternatives, I chose to store the appointment ID and return the current appointment representation, and asked the assistant to update the code, tests, and contract consistently.

Verification was part of the collaboration, not an assumption that generated code was correct. The assistant ran the integration suite and exercised the documented API flow. Early checks exposed a PostgreSQL time-zone startup failure and a test-fixture isolation issue; the assistant corrected them and reran the checks. Controlled concurrency tests use PostgreSQL locks to exercise competing booking requests and same-key retries. I also walked through the Postman collection against the running service, checking end-to-end responses and behavior from the client's perspective. The [archived OpenSpec changes](openspec/changes/archive/) and repository history retain the design and task records; the test commands and collection above let reviewers repeat these checks.

The tests provide evidence for the exercised scenarios, not proof of every possible production failure. In particular, production authentication, authorization, tenant isolation, resource calendars, and key-retention policy need further work. I would use the technical interview to explain the design choices and their limits.
