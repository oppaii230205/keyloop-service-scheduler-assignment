# API contract

Status: agreed design target; examples are illustrative and no endpoints have been implemented. Seed data or documented IDs will support the demonstration. JSON identifiers are UUIDs.

## Create appointment

`POST /api/v1/appointments` requires `Content-Type: application/json` and a client-generated UUID `Idempotency-Key`.

```json
{
  "customerId": "11111111-1111-4111-8111-111111111111",
  "vehicleId": "22222222-2222-4222-8222-222222222222",
  "dealershipId": "33333333-3333-4333-8333-333333333333",
  "serviceTypeId": "44444444-4444-4444-8444-444444444444",
  "startTime": "2027-01-10T09:00:00+07:00"
}
```

The offset is required. The application calculates the end from the service duration and selects a technician and bay. A committed success returns `201 Created` and `Location: /api/v1/appointments/aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa`:

```json
{
  "id": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
  "customerId": "11111111-1111-4111-8111-111111111111",
  "vehicleId": "22222222-2222-4222-8222-222222222222",
  "dealershipId": "33333333-3333-4333-8333-333333333333",
  "serviceTypeId": "44444444-4444-4444-8444-444444444444",
  "technicianId": "55555555-5555-4555-8555-555555555555",
  "serviceBayId": "66666666-6666-4666-8666-666666666666",
  "startTime": "2027-01-10T02:00:00Z",
  "endTime": "2027-01-10T03:00:00Z",
  "createdAt": "2027-01-01T08:00:00Z"
}
```

Times are returned in UTC. `GET /api/v1/appointments/{id}` returns `200` with the same representation or `404` if absent.

## Errors

Errors use `{ "code": "...", "message": "..." }`, with stable codes and no internal database details.

| HTTP | Example code | Meaning |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | Malformed JSON, invalid UUID or timestamp, missing or invalid key, or missing field |
| 404 | `DEALERSHIP_NOT_FOUND` | Referenced entity is absent; use corresponding codes for other entities and `APPOINTMENT_NOT_FOUND` for retrieval |
| 422 | `VEHICLE_CUSTOMER_MISMATCH` | Existing vehicle does not belong to customer |
| 422 | `START_TIME_IN_PAST` | New booking start is not in the future |
| 409 | `CAPACITY_UNAVAILABLE` | No qualified technician and bay are available for the full period, or a known overlap constraint is violated |
| 409 | `IDEMPOTENCY_KEY_REUSED` | A successful key is reused with different normalized details |
| 503 | `BOOKING_TEMPORARILY_UNAVAILABLE` | Temporary database or configured lock-wait failure; retry the same operation with the same key |
| 500 | `INTERNAL_ERROR` | Unexpected failure without exposing internals |

Example: `{"code":"CAPACITY_UNAVAILABLE","message":"No suitable technician and service bay are available for the requested time."}`. Do not turn unrelated database errors into capacity conflicts.

## Retry contract

A key identifies one operation. A matching successful retry returns `201`, the same appointment Location and the current appointment representation. The body can change if the appointment or API representation changes. Compare customer, vehicle, dealership, service type and start instant in an unambiguous canonical form; equivalent timestamp offsets represent the same instant. Perform replay before time-dependent validation, so an original success can be replayed after the start. A committed key with different details returns `409`. Only successful results are retained; after rollback the key is not reserved and a later attempt is evaluated anew. The client must use a new key for changed details. Successful records persist for the lifetime of the exercise data; a production expiration policy must specify its reduced guarantee.
