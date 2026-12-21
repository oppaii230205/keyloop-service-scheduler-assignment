# Proposal

## Why

The booking API now supports allocation and retry-safe operations, but operators lack focused signals for distinguishing expected booking conflicts from failures and slow requests. This change makes those outcomes observable without exposing customer or request secrets.

## What Changes

- Add request correlation and structured booking outcome logs with a clear privacy policy.
- Add bounded-cardinality metrics for HTTP latency and booking outcomes, including idempotency outcomes and temporary failures where they can be classified accurately.
- Provide and document a local way to inspect signals, with real-PostgreSQL tests and a repeatable demonstration.
- Preserve existing API and transaction behavior. Distributed tracing infrastructure and production monitoring deployment remain outside scope.

## Capabilities

### New Capabilities

- `booking-observability`: Safe request correlation and operational signals for booking outcomes.

### Modified Capabilities

None in archived main specs. Existing completed changes remain unarchived; this proposal builds on their committed implementation.

## Impact

Adds application instrumentation and observability dependencies, configuration, documentation and tests. Exposes a local metrics inspection endpoint whose access must be restricted for production. Existing booking responses and idempotency guarantees remain unchanged.
