#!/usr/bin/env bash
# From an empty QA project: build frontend/backend, Flyway migrate, run isolated tests, report.
set -Eeuo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
DC=(docker compose -p flight-tracker-qa -f docker-compose.qa.yml)
rm -rf reports/backend-unit reports/backend-integration reports/frontend reports/e2e
mkdir -p reports/{backend-unit,backend-integration,frontend,e2e,load}
printf 'Flight Tracker QA — %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" > reports/summary.txt
failed=0
trap 'code=$?; echo "ERROR: bootstrap or report step failed (exit $code)" | tee -a reports/summary.txt' ERR

function check() {
  local id="$1" service="$2"
  echo "== Testing $id =="
  if "${DC[@]}" --profile qa run --rm "$service" 2>&1 | tee "reports/$id.log"; then
    printf 'PASS %s\n' "$id" >> reports/summary.txt
  else
    printf 'FAIL %s\n' "$id" >> reports/summary.txt
    failed=1
  fi
}

function copy_backend() {
  local kind="$1" folder="$2"
  if [[ -d "backend/target/$folder" ]]; then
    cp -R "backend/target/$folder" "reports/$kind/"
  fi
  if [[ -d backend/target/site/jacoco ]]; then
    cp -R backend/target/site/jacoco "reports/$kind/"
  fi
}

if ! command -v docker >/dev/null 2>&1; then echo 'Docker is required'; exit 2; fi
"${DC[@]}" --profile qa config --quiet
# Ensure the test database is fresh on every run (not the application database).
"${DC[@]}" rm -s -f postgres-it >/dev/null 2>&1 || true
"${DC[@]}" --profile qa up -d --build --wait postgres postgres-it redis wiremock mailpit backend frontend
check backend-unit backend-unit-tests
copy_backend backend-unit surefire-reports
check backend-integration backend-integration-tests
copy_backend backend-integration failsafe-reports
check frontend-unit frontend-unit-tests
check e2e e2e-tests
# Verify US-1 persisted a real flight in PostgreSQL (through Nginx -> Spring Boot).
if "${DC[@]}" exec -T postgres sh -ec \
  'psql -U tracker_user -d flight_tracker_db -At -c "SELECT COUNT(*) FROM flights WHERE flight_iata = '\''ZZ1002'\''" | grep -Eq "^[1-9][0-9]*$"'; then
  echo 'PASS database-persistence' | tee -a reports/summary.txt
else
  echo 'FAIL database-persistence' | tee -a reports/summary.txt
  failed=1
fi
# Verify Flyway succeeded on the QA application database.
if "${DC[@]}" exec -T postgres sh -ec \
  'psql -U tracker_user -d flight_tracker_db -At -c "SELECT COUNT(*) FROM flyway_schema_history WHERE success=false" | grep -qx 0'; then
  echo 'PASS flyway' | tee -a reports/summary.txt
else
  echo 'FAIL flyway' | tee -a reports/summary.txt
  failed=1
fi
cat reports/summary.txt
"${DC[@]}" ps
if (( failed )); then echo 'QA FAILED — inspect reports/*.log'; exit 1; fi
echo 'QA PASSED'
echo 'Frontend: http://localhost:13000 | Backend: http://localhost:18080 | Mailpit: http://localhost:18025'
