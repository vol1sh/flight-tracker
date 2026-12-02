# Flight Tracker — QA runbook (Stage 6)

## One-time installation from supplied QA kit

In an **existing checkout** of `https://github.com/vol1sh/flight-tracker`, extract the kit so it creates
`qa-kit/` in the repository root. On any machine with Python 3, use:

```bash
bash qa-kit/install.sh
```

If Python 3 is not installed, the installer uses the official Python Docker image.
On Windows, run this from Git Bash or WSL with Docker Desktop running.

Installer is repeatable; it adds or updates the QA-specific files and changes `pom.xml`,
`frontend/package.json`, and the analytics threshold. Review `git diff` before committing.
The original production `docker-compose.yml` is **not changed**.

## Stage 6 — single command (Docker/Compose/Bash only)

```bash
bash run.sh
```

This runs the standalone `docker-compose.qa.yml` environment: two PostgreSQL instances,
Redis, WireMock, Mailpit, backend, frontend, isolated backend unit/integration tests, Vitest
and HTTP E2E. Main data stays in a QA-named volume; the integration database is temporary.

- Frontend: http://localhost:13000
- Backend: http://localhost:18080
- Mailpit: http://localhost:18025
- Test report: `reports/summary.txt`
- Full artifacts: `reports/`

When any required test fails, `run.sh` still runs the other test suites and returns **exit code 1**.
The optional Playwright browser E2E is separate because the formal stage-5 rule accepts HTTP E2E.

## Optional real browser test (Playwright)

```bash
mkdir -p reports/browser
docker compose -p flight-tracker-qa -f docker-compose.qa.yml --profile browser run --rm --build browser-e2e-tests
```

## Load test (k6)

```bash
bash load.sh
```

This runs warmed-flight load at 5/50/150 RPS, default 2 min each. Use `DURATION=5m bash load.sh`
for longer acceptance measurements. Results are saved under `reports/load/`.
A passed k6 threshold means the **measured** result met the configured criterion, not that 150 RPS is guaranteed.

## Inspect database and logs

```bash
docker compose -p flight-tracker-qa -f docker-compose.qa.yml ps
docker compose -p flight-tracker-qa -f docker-compose.qa.yml logs --tail=150 backend

docker compose -p flight-tracker-qa -f docker-compose.qa.yml exec -T postgres \
  psql -U tracker_user -d flight_tracker_db -c \
  'SELECT installed_rank,version,success FROM flyway_schema_history ORDER BY installed_rank'
```

## Reset QA only

```bash
docker compose -p flight-tracker-qa -f docker-compose.qa.yml --profile qa --profile load --profile browser down --volumes --remove-orphans
```

**Never run `down --volumes` against your production Compose project!** This command targets
only the separately named QA project and deletes its QA database.

## CI

A separate `.github/workflows/qa.yml` runs `bash run.sh` and uploads `reports/` even if tests fail.
The existing build workflow remains intact.
