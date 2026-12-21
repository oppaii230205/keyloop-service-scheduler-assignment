# Tasks

## 1. API and validation

- [x] 1.1 Define request and response models and stable HTTP error mapping; verify malformed input, unknown records, invalid ownership and past start using API tests.
- [x] 1.2 Implement retrieval by ID; verify an existing appointment is returned and an unknown ID returns 404.

## 2. Transactional allocation

- [x] 2.1 Implement dealership lock, eligibility and full-interval availability selection with deterministic ordering; verify qualified selection, missing capacity and adjacent boundaries against PostgreSQL.
- [x] 2.2 Persist bookings in one transaction and return confirmation after commit; verify rollback on failures and persistence through retrieval.
- [x] 2.3 Add controlled concurrent request tests with one and two eligible resource pairs; verify exactly one success in the first case and two nonconflicting successes in the second.

## 3. Reviewer workflow

- [x] 3.1 Document seed IDs, interim API examples and lack of retry safety; run examples and test commands against the implemented service.
- [x] 3.2 Run the full suite and OpenSpec validation, recording actual results and any remaining limitations.
