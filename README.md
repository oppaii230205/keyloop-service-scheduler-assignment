# Service Scheduler

Foundation work in progress. Booking endpoints are not implemented yet.

## Local setup

Requires Java 21 and Docker Desktop with Compose. Set `JAVA_HOME` to a Java 21 JDK, then from the repository root:

```powershell
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

Stop the application with Ctrl+C and stop PostgreSQL with `docker compose down`. The database volume remains intact. The local credentials are for development only. Override `DB_URL`, `DB_USER`, and `DB_PASSWORD` for another database.

## Sample data and tests

Seed data includes customer `11111111-1111-4111-8111-111111111111`, vehicle `22222222-2222-4222-8222-222222222222`, dealership `33333333-3333-4333-8333-333333333333`, service `44444444-4444-4444-8444-444444444444`, technician `55555555-5555-4555-8555-555555555555`, and bay `66666666-6666-4666-8666-666666666666`. The 60-minute service has a matching technician qualification. Flyway runs the seed migration once; later startups do not overwrite data.

Run `.\mvnw.cmd test` with Docker running. Tests start an isolated PostgreSQL container; they do not use or delete the Compose database.

## Verification performed

On this development machine, `docker compose up -d --wait`, `.\mvnw.cmd -B -DskipTests package`, `.\mvnw.cmd spring-boot:run`, and `.\mvnw.cmd -q test` were run with Java 21. The integration suite exercised migrations, seed data, constraints and repeated migration against PostgreSQL 17.7 in Testcontainers. A separate Compose database restart preserved a committed appointment and idempotency record; the temporary verification records were then removed. Booking API, allocation and idempotency processing are not implemented in this foundation.
