# Postman verification guide

Use these collections to explore the scheduler from a clean checkout. The primary collection uses the existing seed data; the optional collection requires additional reference data.

## Setup

1. Start PostgreSQL and the application using the [repository README](../README.md#build-and-run). Wait until the application has started.
2. In Postman, select **Import** and import [Keyloop-Service-Scheduler.postman_collection.json](Keyloop-Service-Scheduler.postman_collection.json).
3. Open the collection's **Variables** and check that `baseUrl` is `http://localhost:8080`. No separate environment is needed. If an active environment defines variables with the same names, its values may override the collection values; select no environment or check them before running.
4. Select the collection and use **Run collection**, with one iteration and the requests in their listed order. Inspect each response and its **Test Results**. Alternatively, send the requests individually in order.

The first request generates a new future start time and idempotency key and stores the returned appointment ID in collection variables. Requests 02–08 use that state. The validation requests also use the generated start time, so run request 01 before sending them individually. Re-running request 01 starts a new scenario and overwrites the collection's working variables; it does not remove earlier appointments.

## What to try

| Folder | What it demonstrates |
| --- | --- |
| **01 Booking, idempotency and boundaries** | Create and retrieve; retry with the same key; equivalent time-zone offsets; changed request with the same key; overlapping requests; and a back-to-back booking. |
| **02 Validation and error handling** | Missing or invalid keys, malformed input and UUIDs, invalid timestamps, a past start, unknown records, unknown route, and unsupported method. |
| **03 Health and observability** | Health, booking outcome counters, and the HTTP request timer. Run after booking requests so the counters exist. |

Each request checks its expected HTTP status and correlation header. Most error requests also check the stable error code. The creation request checks the seeded resource assignments and 60-minute duration. Select the request's **Scripts** tab to inspect or modify the assertions.

The main run creates **two persistent appointments**: the initial booking and the adjacent booking. It does not delete data. If there are existing bookings in the randomly selected period, the first request can return `409`; run request 01 again to choose a different period. Do not use this collection against production: it has no authentication and intentionally creates records.

## Optional fixture-dependent cases

The default dataset has one customer, one service qualification, and one bay. To explore customer ownership, technician qualification, and missing-bay behavior, use a **disposable, seeded development database** and explicitly apply the optional fixture once from the repository root:

```powershell
Get-Content -Raw postman\optional-fixtures.sql | docker compose exec -T db psql -U scheduler -d scheduler -v ON_ERROR_STOP=1
```

The script inserts additional reference records; it does not remove or reset existing data. It assumes the default Compose service and seed data. Import [Keyloop-Optional-Fixtures.postman_collection.json](Keyloop-Optional-Fixtures.postman_collection.json), check its `baseUrl`, and run its three requests. They demonstrate a vehicle/customer mismatch, a service with no qualified technician, and a dealership with a qualified technician but no bay. These requests should be rejected and do not create appointments.

## Concurrency and failure scenarios

Postman's collection runner sends the requests in this collection sequentially. It does **not** prove the behavior of simultaneous bookings, same-key contention, a database lock timeout, or rollback after an insertion failure. Those cases are covered by the real-PostgreSQL integration suite:

```powershell
.\mvnw.cmd test
```

See `BookingApiIntegrationTest` for controlled concurrent booking and idempotency cases, lock timeout, and forced rollback. The suite uses separate Testcontainers databases and requires Docker. Do not stop the database or force failures against data you need to retain.

## Troubleshooting

- **Connection refused:** Confirm the application started, Docker is running, and the collection `baseUrl` matches the API port.
- **Unresolved variables or a retrieval failure:** Run request 01 successfully first. Confirm an active environment is not overriding the collection variables.
- **Unexpected `409` on creation:** The selected period may already be booked. Run request 01 again to generate a new time and key.
- **Missing metric:** Send a booking request first; counters exist only after a corresponding event and reset when the application restarts.
- **Optional cases fail with `404`:** Apply the optional fixture script to the same disposable database used by the running application.

The standard and optional collections were checked with Newman against the local service: 28 requests / 85 assertions and 3 requests / 9 assertions respectively, with no failures. This verifies the collection through the Postman-compatible runner; it is not a substitute for the concurrent integration tests or a claim of testing every possible failure.
