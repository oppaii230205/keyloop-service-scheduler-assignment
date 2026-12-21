# Design

## Context

The current booking service starts a READ COMMITTED transaction and locks the dealership before allocating resources. The idempotency table already exists. The API currently accepts bookings without a key and is explicitly documented as an interim contract.

## Goals / Non-Goals

**Goals:** A successful booking and its replay data commit atomically; callers can safely repeat a matching request.

**Non-Goals:** Retaining failed results, production key expiry, multi-tenant scoping, cancellation and external notifications.

## Decisions

- Validate the UUID key and request shape at the HTTP boundary. Normalize customer, vehicle, dealership, service and start instant into an unambiguous fingerprint. Preserve the existing microsecond precision rule and avoid hashing raw JSON.
- Claim the key first within the same Spring-managed transaction as booking, using a non-deferrable unique key and `INSERT ... ON CONFLICT DO NOTHING RETURNING`. If the insert returns no row, read the record in a separate statement under READ COMMITTED; compare the fingerprint and replay or reject. Do not proceed as a new booking when an expected committed record is absent.
- For a new claim, acquire the dealership lock, check availability, insert the appointment, and complete the idempotency record before commit. An incomplete claim must never be committed. Roll back the entire transaction on unsuccessful booking or later failure. Replay is checked before time-dependent validation.
- Store the appointment ID with the key and retrieve that appointment on retry. The controller returns a typed appointment and reconstructs the Location; its current representation may differ from the original body. Success is returned only after commit.
- Successful records are retained for the lifetime of the exercise data. Failed attempts leave no committed claim. In a multi-tenant system the key scope and retention policy need redesign.

## Risks / Trade-offs

- [Contention] Same-key inserts wait for the first transaction; bounded timeout failures must not be mistaken for a new claim. Clients retry the same operation with the same key.
- [Consistency] Booking and key-to-appointment mapping must use one transaction; test rollback after insert and before commit.
- [Evolution] A retry returns the current appointment representation, so later changes to the appointment or API can change the body. Document this contract.

## Migration Plan

Use a forward migration to remove the unused response status and body columns; do not edit already-applied migrations. Removing the columns discards any stored response snapshots, which is acceptable for this development database. Existing interim bookings have no keys and cannot be retroactively replayed.
