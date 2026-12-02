#!/usr/bin/env bash
set -Eeuo pipefail
# Git Bash/MSYS must not rewrite Linux paths passed to Docker.
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'
cd "$(dirname "${BASH_SOURCE[0]}")/.."
mode=${1:---demo}
case "$mode" in --demo|--live|--test-only) ;; *) echo 'Usage: bash scripts/coursework.sh [--demo|--live|--test-only]' >&2; exit 2;; esac
if docker compose version >/dev/null 2>&1; then compose=(docker compose)
elif command -v docker-compose >/dev/null 2>&1; then compose=(docker-compose)
else echo 'Docker Compose not found' >&2; exit 2; fi
docker info >/dev/null
# Each run has an independent QA project and archives previous evidence without deleting it.
qa_project="flightqa-$$"
qa=("${compose[@]}" -p "$qa_project" -f compose.coursework-qa.yml)
deploy=("${compose[@]}" -f docker-compose.yml)
if [[ "$mode" == --demo ]]; then deploy+=(-f docker-compose.mock.yml); fi
if [[ -e reports ]]; then mv reports "reports-$(date -u +%Y%m%dT%H%M%SZ)-$$"; fi
mkdir -p reports/{unit,integration,frontend,e2e,load,logs}
exec > >(tee reports/run.log) 2>&1
cleanup() {
  local rc=$?
  trap - EXIT
  set +e
  "${qa[@]}" ps -a > reports/logs/qa-ps.txt 2>&1
  "${qa[@]}" logs --no-color > reports/logs/qa-services.log 2>&1
  "${qa[@]}" down -v --remove-orphans >> reports/logs/qa-cleanup.log 2>&1
  echo "COURSEWORK EXIT=$rc"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
step() { printf '\n==> %s\n' "$1"; }
wait_healthy() {
  local service=$1 id state
  shift
  local -a stack=("$@")
  for ((i=0;i<150;i++)); do
    id=$("${stack[@]}" ps -q "$service" 2>/dev/null || true)
    if [[ -n "$id" ]]; then
      state=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$id" 2>/dev/null || true)
      [[ "$state" == healthy || "$state" == running ]] && return 0
      if [[ "$state" == unhealthy || "$state" == exited || "$state" == dead ]]; then
        "${stack[@]}" logs --tail=80 "$service" || true; return 1
      fi
    fi
    sleep 2
  done
  echo "Readiness timeout: $service" >&2; return 1
}
step 'Environment and Compose validation'
{ date -u; docker version; "${compose[@]}" version; docker info --format 'CPUs={{.NCPU}} RAM={{.MemTotal}} OS={{.OperatingSystem}}'; if command -v git >/dev/null; then git rev-parse HEAD || true; git status --short || true; fi; } > reports/environment.txt
"${qa[@]}" config -q
step 'Backend unit and contract tests'
"${qa[@]}" build unit integration frontend-test
"${qa[@]}" run --rm -T --no-deps unit |& tee reports/logs/unit.log
step 'Frontend tests'
"${qa[@]}" run --rm -T --no-deps frontend-test |& tee reports/logs/frontend.log
step 'Integration tests with separate PostgreSQL and Redis'
"${qa[@]}" up -d postgres-test redis-test wiremock
wait_healthy postgres-test "${qa[@]}"
wait_healthy redis-test "${qa[@]}"
"${qa[@]}" run --rm -T --no-deps integration |& tee reports/logs/integration.log
step 'Build and start actual application on separate QA data'
"${qa[@]}" up -d --build postgres redis wiremock backend frontend
wait_healthy backend "${qa[@]}"
wait_healthy frontend "${qa[@]}"
step 'Flyway migrations on fresh QA database'
"${qa[@]}" exec -T postgres psql -v ON_ERROR_STOP=1 -U qa_user -d coursework_qa -c 'SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank;' | tee reports/logs/migrations.txt
migration_ok=$("${qa[@]}" exec -T postgres psql -At -v ON_ERROR_STOP=1 -U qa_user -d coursework_qa -c 'SELECT count(*) > 0 AND bool_and(success) FROM flyway_schema_history;')
[[ "$migration_ok" == t ]]
step 'HTTP integration through Nginx, real backend and PostgreSQL'
"${qa[@]}" run --rm -T --no-deps e2e |& tee reports/logs/e2e.log
step 'Check persisted rows and history directly in PostgreSQL'
"${qa[@]}" exec -T postgres psql -v ON_ERROR_STOP=1 -U qa_user -d coursework_qa -c "SELECT f.flight_iata,f.flight_date,f.status,count(l.id) AS events FROM flights f LEFT JOIN flight_status_logs l ON l.flight_id=f.id WHERE f.flight_iata LIKE 'QX91%' GROUP BY f.id ORDER BY f.flight_iata,f.flight_date;" | tee reports/logs/persistence.txt
persist_ok=$("${qa[@]}" exec -T postgres psql -At -v ON_ERROR_STOP=1 -U qa_user -d coursework_qa -c "SELECT count(*)=2 AND count(*) FILTER(WHERE flight_date='2026-10-25' AND status='DELAYED')=1 AND count(*) FILTER(WHERE flight_date='2026-10-26' AND status='LANDED')=1 FROM flights WHERE flight_iata='QX9101';")
[[ "$persist_ok" == t ]]
step 'Load tests, actual measured results (QA only)'
load_rc=0
for rate in 5 150; do
  "${qa[@]}" run --rm -T --no-deps -e LOAD_RATE="$rate" -e LOAD_DURATION=60s load |& tee "reports/logs/load-$rate.log" || load_rc=1
done
step 'Collect test summary'
"${qa[@]}" run --rm -T --no-deps --entrypoint python e2e /qa/summary.py | tee reports/summary.txt
[[ "$load_rc" == 0 ]] || { echo 'Load test thresholds failed; inspect reports/load and reports/logs.' >&2; exit 1; }
if [[ "$mode" == --test-only ]]; then echo 'QA passed; deployment not requested.'; exit 0; fi
step 'Deploy application (persistent data, independent of QA)'
"${deploy[@]}" config -q
"${deploy[@]}" up -d --build
wait_healthy backend "${deploy[@]}"
# Frontend in original compose may have no healthcheck: validate actual HTTP response.
for ((i=0;i<60;i++)); do
  if "${deploy[@]}" exec -T frontend wget -q -O /dev/null http://127.0.0.1:80/; then break; fi
  sleep 2
done
"${deploy[@]}" exec -T frontend wget -q -O /dev/null http://127.0.0.1:80/
"${deploy[@]}" exec -T backend curl -fsS http://localhost:8080/actuator/health | tee reports/logs/deploy-health.json
"${deploy[@]}" ps | tee reports/logs/deploy-ps.txt
printf '\nDeployment ready: http://localhost:3000\nReports: reports/\n'
