# Flight Tracker — QA test plan (Stage 5)

## Test scope

- **Unit backend:** pre-existing JUnit/Mockito tests plus `AnalyticsBoundaryTest`,
  `EmailSubscriptionServiceTest`, `FlightNotificationServiceTest`, `FlightChangeDetectorTest`.
- **Unit frontend:** pre-existing React Testing Library/Vitest tests plus
  `EmailSubscriptionForm.test.tsx`.
- **Repository integration:** existing `FlightRepositoryIntegrationTest`, new
  `DatabaseMigrationIT` and `FlightAnalyticsRepositoryIT`, running on a **separate** PostgreSQL.
- **Required end-to-end:** `tests/e2e/flight-e2e.mjs` runs Node HTTP assertions through
  Nginx -> real Spring Boot -> database/Redis/WireMock. `run.sh` also checks saved DB rows.
- **Optional browser E2E:** Playwright through the real React form.
- **Load:** k6 `constant-arrival-rate` against a warmed, deterministic mock flight;
  5/50/150 RPS, metric thresholds; separate from required acceptance tests.

## Expected artifacts

| Artifact | Source | Path |
| --- | --- | --- |
| Backend unit XML | Maven Surefire | `reports/backend-unit/surefire-reports/` |
| Backend integration XML | Maven Failsafe | `reports/backend-integration/failsafe-reports/` |
| Java JaCoCo HTML | Maven | `reports/backend-*/jacoco/` |
| Frontend JUnit XML | Vitest | `reports/frontend/frontend-junit.xml` |
| Frontend coverage | Vitest v8 | `reports/frontend/coverage/` |
| HTTP E2E XML | Node builtin assertions | `reports/e2e/e2e-junit.xml` |
| Browser E2E | Playwright (optional) | `reports/browser/` |
| Load results | k6 | `reports/load/` |
| Overview | `run.sh` | `reports/summary.txt` |

## Pass conditions

1. Every mandatory container command exits `0`.
2. Main backend and frontend are healthy.
3. PostgreSQL Flyway history has no failed migration.
4. The searched `ZZ1002` execution is persisted.
5. `run.sh` fails with a nonzero code when a mandatory test fails.
6. Separate QA database data must not modify any production Compose volumes.

Do **not** mark a stage passed based only on generated configuration or a green health check.
All project metrics must come from actual execution on the target machine.
