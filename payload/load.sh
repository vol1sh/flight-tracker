#!/usr/bin/env bash
set -Eeuo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
mkdir -p reports/load
: > reports/load/summary.txt
DC=(docker compose -p flight-tracker-qa -f docker-compose.qa.yml)
failed=0
for rate in 5 50 150; do
  echo "=== k6 ${rate} RPS ==="
  export RATE="$rate" DURATION="${DURATION:-2m}"
  if "${DC[@]}" --profile load run --rm load-tests 2>&1 | tee "reports/load/${rate}rps.log"; then
    echo "PASS ${rate} RPS threshold" >> reports/load/summary.txt
  else
    echo "FAIL ${rate} RPS threshold" >> reports/load/summary.txt
    failed=1
  fi
  if [[ -f reports/load/summary.json ]]; then
    cp reports/load/summary.json "reports/load/${rate}rps.json"
  fi
done
cat reports/load/summary.txt
exit "$failed"
