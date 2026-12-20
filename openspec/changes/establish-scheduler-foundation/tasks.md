# Tasks

## 1. Application and local database

- [ ] 1.1 Select compatible Spring Boot and dependency versions, configure Java 21 and Maven wrapper, and verify the wrapper builds the application.
- [ ] 1.2 Configure local PostgreSQL with persistent storage and document startup and shutdown commands; verify application startup against a fresh database.

## 2. Data model and seed data

- [ ] 2.1 Add versioned migrations for reference, appointment and idempotency tables with required keys and relationship constraints; verify fresh migration and rejection of mismatched ownership, technician dealership, bay dealership, and missing required references against PostgreSQL.
- [ ] 2.2 Add positive-duration and interval checks plus technician and bay exclusion constraints; verify zero and negative service durations, invalid appointment periods, technician and bay overlaps are rejected, and back-to-back periods are accepted against PostgreSQL.
- [ ] 2.3 Add deterministic, repeatable sample data and document IDs; verify a clean database contains a complete eligible booking example and repeat startup preserves existing data.

## 3. Integrated verification

- [ ] 3.1 Configure real-PostgreSQL integration tests and verify the full test suite runs with Docker, including persistence across a database restart with its volume retained.
- [ ] 3.2 Run the documented clean setup and test instructions, record actual commands and results, and confirm no booking API is claimed as complete.
