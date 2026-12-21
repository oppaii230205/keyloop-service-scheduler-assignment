# Proposal

## Why

The persistent foundation cannot yet accept or retrieve appointments. This change adds the core service workflow and protects allocation under competing requests.

## What Changes

- Expose booking and retrieval endpoints, validate requests, allocate resources and persist appointments transactionally.
- Serialize allocation per dealership and test real concurrent requests against PostgreSQL.
- Document and test an interim API. Retry-safe idempotency is a separate following change, so this milestone is not the final agreed API contract and must not be presented as retry-safe.

## Capabilities

### New Capabilities

- `appointment-booking`: Request and retrieve appointments while respecting eligibility and resource availability.

### Modified Capabilities

None. The completed foundation change is not yet archived into main specs.

## Impact

Adds Spring MVC and service code, PostgreSQL queries, error handling, integration tests, and interim documentation. The eventual required idempotency header and replay behavior are deferred to the next change; API examples must clearly label this limitation.
