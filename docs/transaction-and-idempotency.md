# Booking transaction and idempotency

Status: implemented for the current booking flow; see the README for verification results. The transaction protects one confirmed booking and its replay result as a unit.

## Booking sequence

1. Validate request shape. Begin a Spring-managed transaction using PostgreSQL READ COMMITTED.
2. Atomically claim the UUID key using a unique constraint. If already committed, read the record in a subsequent statement and replay matching success or reject mismatched reuse. Replay occurs before the future-start rule.
3. For a new claim, lock the dealership row with `SELECT ... FOR UPDATE`. Every reservation writer must acquire the same lock before checking availability and hold it through commit or rollback.
4. Validate referenced entities and business relationships, check the start is still in the future, calculate the end, and choose an eligible technician and bay at the dealership. Availability uses `existing.start < requested.end AND requested.start < existing.end`.
5. Insert the appointment and complete the key-to-appointment mapping. Commit both together. Return 201 only after commit succeeds.
6. For validation or capacity failures, roll back the key claim. Unrelated database failures must not be reported as capacity conflicts.

READ COMMITTED gives each statement a fresh view, so the availability query must run after acquiring the dealership lock. A later booking sees the previous lock holder's committed appointment. The lock serializes all booking decisions at one dealership; another dealership can proceed independently. All writers must follow the same protocol. The database exclusion constraints provide a second safeguard. No external calls should be made while holding the lock.

## Concurrent requests using the same key

A concrete claim statement is:

```sql
INSERT INTO idempotency_record (key, request_fingerprint, created_at)
VALUES (:key, :fingerprint, :created_at)
ON CONFLICT (key) DO NOTHING
RETURNING key;
```

A returned row means this transaction claimed the key and may continue. No returned row means another transaction committed the key; use a **separate SQL statement** to read it under READ COMMITTED, compare fingerprints, and retrieve the appointment or reject. Do not create another booking in that branch. The unique constraint must be non-deferrable. Handle timeout, cancellation and unexpected missing records as failures, not permission to create a duplicate.

```mermaid
sequenceDiagram
    participant A as Request A
    participant DB as PostgreSQL
    participant B as Request B
    A->>DB: Begin transaction and insert K
    DB-->>A: K claimed
    B->>DB: Attempt to insert K
    Note over B,DB: B waits for A to commit or roll back
    A->>DB: Save appointment and key mapping
    A->>DB: Commit
    DB-->>B: Insert returns no row
    B->>DB: Read K in a separate statement
    DB-->>B: Return saved result for comparison
```

If A rolls back, its claim disappears and B's insert can succeed. If A commits, B's insert does nothing and B reads the committed record. A successful claim and appointment commit together. Failed validation or capacity attempts are not retained. Use a deterministic canonical fingerprint of customer, vehicle, dealership, service type and start instant; do not hash raw JSON. Choose and document timestamp precision consistently with storage so distinct instants are not silently conflated.

## Failures and Spring boundary

- Business failures must trigger rollback, including the claimed key. Spring rollback behavior and transaction proxy invocation must be tested rather than assumed.
- A known exclusion violation aborts the transaction; map it only after rollback. Other database errors are not capacity conflicts.
- Bound database lock waits. A timed-out request returns a temporary error and the client retries the same operation with the same key.
- If the connection is lost around commit, the outcome may be unknown. Do not report success without a confirmed commit. A same-key retry replays the result if committed or starts a new attempt if not.
- Keep acquisition order key then dealership, and return success only after the transactional service call commits. Avoid external calls inside the transaction.

## Verification plan

Use real PostgreSQL integration tests with controlled synchronization: overlap boundaries and each exclusion constraint; same-dealership competing bookings with one and two resource pairs; a successful replay; changed request under an existing key; concurrent same-key requests; rollback after appointment insert and retry after rollback; persistence after restart; and a bounded lock-wait failure. Confirm API status, Location, appointment identity and current representation on retry. Unit-test normalization, qualification, duration and validation. Record actual commands and results when implemented; these tests are not yet complete.
