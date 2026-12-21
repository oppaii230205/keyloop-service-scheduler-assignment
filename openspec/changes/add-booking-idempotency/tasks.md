# Tasks

## 1. Key and transactional claim

- [x] 1.1 Require a UUID header and normalize booking fingerprints; verify invalid keys, changed details and equivalent timestamp offsets through API tests.
- [x] 1.2 Implement atomic key claim and successful replay within the existing booking transaction; verify the same appointment and Location are returned after retry, including after the requested start has passed and after the appointment representation changes.

## 2. Failure and concurrency

- [x] 2.1 Ensure unsuccessful attempts roll back the claim and any appointment; verify capacity failure, retry, and a forced failure after appointment insertion against PostgreSQL.
- [x] 2.2 Test controlled concurrent identical and different requests using one key; verify matching replays, mismatched conflict, and only one committed appointment.
- [x] 2.3 Exercise wait timeout or cancellation without allowing a duplicate; verify same-key retry resolves the eventual committed or rolled-back outcome.

## 3. Documentation and verification

- [x] 3.1 Update README and API examples to require the key, explain success-only retention and remove the interim warning; run the documented request and replay.
- [x] 3.2 Run the complete PostgreSQL integration suite and strict OpenSpec validation, recording actual results and remaining limitations.
