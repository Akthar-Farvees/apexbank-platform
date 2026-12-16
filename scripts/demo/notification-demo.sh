#!/usr/bin/env bash
# Usage: ./scripts/demo/notification-demo.sh
# Shows service-only delivery, idempotent repeats, the owner reading notifications through the gateway
# and the append-only audit trail. Needs Docker and deploy/local/.env (scripts/init-local-env.sh).
# Builds and starts the Compose stack, and stops it at the end; the database volume is kept. If a step
# fails the script exits non-zero and leaves the stack running, to look at.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

C=(docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env)
BASE=http://localhost:8080
PASSWORD="Demo-1-$(openssl rand -hex 12)"   # throwaway accounts, new on every run
JSON='Content-Type: application/json'

field() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
fail() { echo "FAILED: $*" >&2; exit 1; }
expect() {   # $1 = status code, $2 = response with the code on its last line
  printf '%s\n' "${2%$'\n'*}  -> ${2##*$'\n'}"
  [[ "${2##*$'\n'}" == "$1" ]] || fail "expected $1"
}
# A throwaway curl container on the Compose network. Credentials go in on stdin, not on a command line.
in_network() {   # $1 = curl config line, then curl arguments
  local config=$1; shift
  printf '%s\n' "$config" | docker run --rm -i --network apexbank_default curlimages/curl:8.24.0 \
    -K - -sS -w '\n%{http_code}' "$@"
}
psql_notification() {   # as the service's own database user
  "${C[@]}" exec -T postgres psql -U notification_user -d notification_db -v ON_ERROR_STOP=1 -At -c "$1"
}

./scripts/build-images.sh   # Maven jars, then the Docker images (the Dockerfiles do not run Maven)
"${C[@]}" up -d --wait
"${C[@]}" restart api-gateway && "${C[@]}" up -d --wait   # clears the in-memory rate limits

echo "## register and log in a customer"
EMAIL="notify-$(date +%s)@example.com"
CUSTOMER_ID=$(curl -sS -H "$JSON" -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\",\"fullName\":\"Demo\"}" \
  $BASE/api/v1/auth/register | field userId)
USER_TOKEN=$(curl -sS -H "$JSON" -d "{\"email\":\"$EMAIL\",\"password\":\"$PASSWORD\"}" \
  $BASE/api/v1/auth/login | field accessToken)
[[ -n "$CUSTOMER_ID" && -n "$USER_TOKEN" ]] || fail "registration or login"
echo "customer $CUSTOMER_ID"

echo "## get a payment-service token"
SECRET=$(sed -n 's/^PAYMENT_SERVICE_CLIENT_SECRET=//p' deploy/local/.env)
SERVICE_TOKEN=$(in_network "user = \"payment-service:$SECRET\"" -X POST \
  http://identity-service:8081/internal/v1/service-tokens | field accessToken)
[[ -n "$SERVICE_TOKEN" ]] || fail "no service token"
echo "received"

REFERENCE=$(cat /proc/sys/kernel/random/uuid)
BODY="{\"customerId\":\"$CUSTOMER_ID\",\"type\":\"PAYMENT_RECEIVED\",\"title\":\"Money received\",\"message\":\"You received LKR 1,000.00.\",\"referenceId\":\"$REFERENCE\"}"
send() {   # $1 = bearer token
  in_network "header = \"Authorization: Bearer $1\"" -H "$JSON" -d "$BODY" \
    http://notification-service:8085/internal/v1/notifications
}

echo "## send, then send the same event again"
FIRST=$(send "$SERVICE_TOKEN"); expect 201 "$FIRST"
REPEAT=$(send "$SERVICE_TOKEN"); expect 201 "$REPEAT"
[[ "$REPEAT" == "$FIRST" ]] || fail "the repeat answered differently"
COUNTS=$(psql_notification "SELECT (SELECT count(*) FROM notification WHERE reference_id = '$REFERENCE'),
  (SELECT count(*) FROM audit_record WHERE reference_id = '$REFERENCE')")
echo "same response; notifications|audit records for this event: $COUNTS"
[[ "$COUNTS" == "1|1" ]] || fail "expected 1|1"

echo "## the customer's own token cannot send"
expect 403 "$(send "$USER_TOKEN")"

echo "## the customer reads it through the gateway"
MINE=$(curl -sS -w '\n%{http_code}' -H "Authorization: Bearer $USER_TOKEN" $BASE/api/v1/notifications/me)
expect 200 "$MINE"
[[ "$MINE" == *"$REFERENCE"* ]] || fail "the notification is not listed"
expect 404 "$(curl -sS -w '\n%{http_code}' -X POST $BASE/internal/v1/notifications)"

echo "## the audit trail cannot be changed"
for sql in "UPDATE audit_record SET event_type = 'X'" "DELETE FROM audit_record"; do
  if output=$(psql_notification "$sql" 2>&1); then
    fail "$sql was allowed"
  fi
  echo "$sql  -> $(grep -m1 ERROR <<<"$output")"
  grep -q 'append-only' <<<"$output" || fail "refused for another reason"
done

echo "## logs"
"${C[@]}" logs notification-service | grep -E 'Notification sent|Duplicate delivery' | tail -2
echo "lines with the title or message: $("${C[@]}" logs notification-service api-gateway | grep -cE 'Money received|You received LKR' || true)"

"${C[@]}" down
