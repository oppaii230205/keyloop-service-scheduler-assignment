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
- Store the original successful response status and JSON body, with appointment ID to reconstruct Location. Ensure serialization and replay preserve the public representation; test actual HTTP responses. Success is returned only after commit.
- Successful records are retained for the lifetime of the exercise data. Failed attempts leave no committed claim. In a multi-tenant system the key scope and retention policy need redesign.

## Risks / Trade-offs

- [Contention] Same-key inserts wait for the first transaction; bounded timeout failures must not be mistaken for a new claim. Clients retry the same operation with the same key.
- [Consistency] Booking and replay data must use one transaction, including serialization failures; test rollback after insert and before commit.
- [Evolution] Persisted response bodies bind replays to the original representation; document this contract when changing API versions.

## Migration Plan

Use the existing table if it supports the final representation. Add a forward migration only if needed; do not edit already-applied migrations or delete existing data. Existing interim bookings have no keys and cannot be retroactively replayed.
