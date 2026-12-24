#!/usr/bin/env bash
# Usage: [BASE_URL=https://host] scripts/golden-path.sh
# Runs the golden path (AGENTS.md Section 10) against http://localhost:8080 with Newman, then checks that the
# ledger balances. Needs Docker, Node.js (npm) and deploy/local/.env (scripts/init-local-env.sh).
# With another BASE_URL (a deployed environment) it needs only Node.js and curl: it starts nothing, and skips the
# ledger check, which reads the local database.
# Starts the Compose stack if it is not up and healthy, and leaves it running. A stack that is already up is
# used as it is: after a code change, rebuild it first with `scripts/build-images.sh` and
# `scripts/compose.sh up -d --wait`.
# Reports: newman/golden-path.txt (what was printed), newman/golden-path.xml (JUnit) and newman/ledger.txt
# (the ledger check).
# Exit status: 0 only if every assertion passed and the ledger balances.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

E2E_DIR=tests/e2e
NEWMAN="$E2E_DIR/node_modules/.bin/newman"
LOCAL_URL=http://localhost:8080
BASE=${BASE_URL:-$LOCAL_URL}
BASE=${BASE%/}
HEALTH_TIMEOUT=120
REPORT=newman/golden-path.txt
compose=(./scripts/compose.sh)

command -v npm > /dev/null || { echo "npm not found: install Node.js" >&2; exit 2; }
if [[ "$BASE" == "$LOCAL_URL" ]]; then
  [[ -f deploy/local/.env ]] || { echo "deploy/local/.env not found: run scripts/init-local-env.sh" >&2; exit 2; }

  wanted="$("${compose[@]}" config --services | sort)"
  healthy="$("${compose[@]}" ps --format '{{.Service}} {{.Health}}' | awk '$2 == "healthy" { print $1 }' | sort)"
  if [[ "$wanted" != "$healthy" ]]; then
    echo "## building the images (Maven jars, then Docker)"
    ./scripts/build-images.sh
    echo "## starting the stack"
    "${compose[@]}" up -d --wait
  fi
fi

echo "## waiting for the gateway (up to $HEALTH_TIMEOUT s)"
deadline=$(( SECONDS + HEALTH_TIMEOUT ))
until [[ "$(curl -sS --max-time 5 "$BASE/actuator/health" 2> /dev/null || true)" == *'"status":"UP"'* ]]; do
  (( SECONDS < deadline )) || { echo "gateway not UP after $HEALTH_TIMEOUT s" >&2; exit 1; }
  sleep 2
done

# Newman and its whole dependency tree come from tests/e2e/package-lock.json (versions and integrity hashes), with
# no install scripts. Reinstalled only when the lockfile is newer than the installed tree.
if [[ ! -x "$NEWMAN" || "$E2E_DIR/package-lock.json" -nt "$E2E_DIR/node_modules/.package-lock.json" ]]; then
  echo "## installing Newman from $E2E_DIR/package-lock.json"
  (cd "$E2E_DIR" && npm ci --ignore-scripts --no-audit --no-fund)
fi

mkdir -p newman
rm -f "$REPORT" newman/golden-path.xml newman/ledger.txt

run_newman() {
  "$NEWMAN" run tests/e2e/golden-path.postman_collection.json \
    -e tests/e2e/local.postman_environment.json --env-var "baseUrl=$BASE" \
    --color off --reporters cli,junit --reporter-junit-export newman/golden-path.xml 2>&1 | tee "$REPORT"
}

status=0
run_newman || status=$?

# A 429 on login or register (earlier runs used up the minute's allowance): wait as told, then rerun once.
wait_for="$(sed -n 's/.*golden-path: rate limited, retry-after=\([0-9][0-9]*\).*/\1/p' "$REPORT" | head -n 1)"
if (( status != 0 )) && [[ -n "$wait_for" ]]; then
  echo "## rate limited: waiting $(( wait_for + 1 )) s, then running once more"
  sleep $(( wait_for + 1 ))
  status=0
  run_newman || status=$?
fi

echo "## ledger"
ledger=0
if [[ "$BASE" == "$LOCAL_URL" ]]; then
  ./scripts/check-ledger.sh 2>&1 | tee newman/ledger.txt || ledger=$?
else
  echo "skipped: the database of $BASE is not reachable from here" | tee newman/ledger.txt
fi

if (( status != 0 || ledger != 0 )); then
  echo "GOLDEN PATH FAILED (newman $status, ledger $ledger). See $REPORT" >&2
  exit 1
fi
echo "GOLDEN PATH PASSED. Reports: $REPORT, newman/golden-path.xml"
