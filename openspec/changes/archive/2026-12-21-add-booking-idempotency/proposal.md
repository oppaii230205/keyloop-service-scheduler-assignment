# Proposal

## Why

The booking API can commit an appointment even if its response is lost. Retrying the request can create a second appointment when another resource pair is available. A client needs a safe way to recover the original successful result.

## What Changes

- Require a client-generated UUID `Idempotency-Key` on booking requests.
- Atomically claim the key and commit the successful replay record with the appointment.
- Replay matching successful requests and reject a successful key reused with different details.
- Verify retry and concurrent-claim behavior against PostgreSQL, and update API documentation.

## Capabilities

### New Capabilities

- `booking-idempotency`: Safe retry and replay of successful appointment creation.

### Modified Capabilities

None in the archived main specs. The completed booking and foundation changes remain unarchived; this capability extends the implemented booking workflow and removes its documented interim limitation.

## Impact

Changes the current interim POST contract: requests without a valid key are rejected. Adds persistence and transaction coordination to the existing Spring Boot service and integration tests; uses the existing idempotency table. Retrieval is unchanged.
