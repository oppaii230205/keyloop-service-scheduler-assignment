# Tasks

## 1. Request correlation and safe logs

- [x] 1.1 Add per-request correlation IDs and structured booking outcome logs; verify responses and corresponding logs share the ID and a retry receives a new ID.
- [x] 1.2 Verify expected failures and unexpected errors produce safe diagnostic events without raw keys, request bodies or personal data; test context cleanup between requests.

## 2. Booking and HTTP metrics

- [x] 2.1 Add locally inspectable HTTP request count and latency metrics; verify an actual request changes the relevant timer or count.
- [x] 2.2 Instrument bounded outcome counters after transaction completion; verify new bookings, replays, capacity conflicts, key conflicts and temporary failures are classified once each.
- [x] 2.3 Force a post-insert transaction failure and verify it is not counted as a committed booking; verify metric labels do not include request or entity identifiers.

## 3. Reviewer workflow

- [x] 3.1 Document local metric inspection, safe logging, production exposure limitations, and a successful booking plus conflict demonstration; run the documented workflow.
- [x] 3.2 Run the complete PostgreSQL integration suite and strict OpenSpec validation, recording actual commands and results without claiming unimplemented tracing infrastructure.
