# Stage 5 and 6 — requirements vs implemented changes

Base inspected: public `vol1sh/flight-tracker`, branch `main`, inspected 2026-11-23.

| Course requirement | Before overlay | Implemented in overlay | Evidence needed after applying |
|---|---|---|---|
| Meaningful unit tests | Existing JUnit/Vitest tests | + analytics thresholds, subscriptions, notification creation, change detector and React subscription tests | Surefire/Vitest XML, actual green run |
| E2E / integration covering at least one US | Existing PostgreSQL integration tests; HTTP E2E unclear | Full US-1 HTTP scenario via frontend reverse proxy and real services; DB persistence assertion, optional browser search | HTTP E2E JUnit XML and DB query |
| Separate integration tests | `FlightRepositoryIntegrationTest` ran under Surefire | Surefire excludes `*IntegrationTest`, `*IT`; Failsafe includes both | Distinct Surefire/Failsafe reports |
| Start DB and apply migrations | Flyway already in Spring Boot | Fresh independent QA database and migration assertion | `flyway_schema_history` query and startup logs |
| Build backend and frontend from Docker | Existing Dockerfiles | Reused as real QA services | `docker compose ... build`, `docker compose ps` |
| Run unit/integration separately in containers | Not in original Compose | Maven/JUnit, Vitest and isolated PostgreSQL test services | `run.sh` summary and exit code |
| Produce final test report | CI output only | Logs, XML, JaCoCo, coverage, summary | actual `reports/` contents |
| One host command (Docker+Compose+Bash) | `docker compose up` did not orchestrate tests | `bash run.sh` **after one-time overlay installation** | run on a fresh Linux VM |
| Load testing (user-requested extra) | Not verified | k6 script and `bash load.sh` | actual RPS, p95, errors, dropped iterations |

## Critical original issue fixed

`AnalyticsService` used `MIN_COMPLETED = 5` while reporting that 10 completed flights were required.
The code threshold is changed to **10**, and the boundary tests prove 9 insufficient / 10 sufficient.
The original method's business logic is otherwise preserved.

## What is NOT established merely by writing these files

- Passing compilation, application boot, all tests, and speed on your target machine — they require Docker execution.
- 150 RPS / p95 < 300 ms — the k6 threshold is configured but **must be measured**.
- 99.5% long-term availability, 100k DAU, PostgreSQL replication, horizontal scaling — not established by test scripts.
- Exhaustive US-2 email delivery, retries, idempotency and full US-3 scenario through React — unit coverage added but not complete.
- Thread-safety under heavy concurrent updates — not proven by the cached-read load scenario.

## Source-level risks / future tasks

1. External AviationStack HTTP may be called while a pessimistic DB row lock is held. Measure slow synchronous requests and rework transaction boundaries only with concurrency tests.
2. Separate stress scenarios for uncached flights, mixed endpoints, external API failures and Mailpit need additional datasets and experiments.
3. For full US-2 E2E, automate confirmation token consumption from Mailpit and status change before claiming email delivery correctness.
4. For production deployment, use real secrets and networks; QA credentials are intentionally demo-only and must never be used publicly.
