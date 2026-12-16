#!/usr/bin/env bash
# Usage: ./scripts/demo/payment-demo.sh
# Shows wallets, idempotent transfers, the business rules, ownership, one disbursement per loan, payments
# while notification-service is down, and a balanced ledger. Needs Docker and deploy/local/.env
# (scripts/init-local-env.sh). Builds and starts the Compose stack, and stops it at the end; the database
# volume is kept. If a step fails the script exits non-zero and leaves the stack running, to look at.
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
signup() {   # $1 = name; prints "<customerId> <token>"
  local email id token
  email="$1-$(date +%s)@example.com"
  id=$(curl -sS -H "$JSON" -d "{\"email\":\"$email\",\"password\":\"$PASSWORD\",\"fullName\":\"Demo\"}" \
    $BASE/api/v1/auth/register | field userId)
  token=$(curl -sS -H "$JSON" -d "{\"email\":\"$email\",\"password\":\"$PASSWORD\"}" \
    $BASE/api/v1/auth/login | field accessToken)
  [[ -n "$id" && -n "$token" ]] || fail "registration or login of $1"
  echo "$id $token"
}
get() {   # $1 = token, $2 = path
  curl -sS -w '\n%{http_code}' -H "Authorization: Bearer $1" "$BASE$2"
}
balance() {   # $1 = token
  get "$1" /api/v1/wallets/me | sed -n 's/.*"balance":\([0-9.]*\).*/\1/p'
}
balances() {   # $1 = expected for A, $2 = expected for B
  local a b
  a=$(balance "$A"); b=$(balance "$B")
  echo "balances: A = $a, B = $b"
  [[ "$a" == "$1" && "$b" == "$2" ]] || fail "expected A = $1, B = $2"
}
pay() {   # $1 = Idempotency-Key, $2 = recipient, $3 = amount; A pays
  curl -sS -w '\n%{http_code}' -H "Authorization: Bearer $A" -H "$JSON" -H "Idempotency-Key: $1" \
    -d "{\"recipientCustomerId\":\"$2\",\"amount\":$3,\"currency\":\"LKR\",\"note\":\"$NOTE\"}" \
    $BASE/api/v1/payments
}

./scripts/build-images.sh   # Maven jars, then the Docker images (the Dockerfiles do not run Maven)
"${C[@]}" up -d --wait
"${C[@]}" restart api-gateway && "${C[@]}" up -d --wait   # clears the in-memory rate limits

echo "## register A, B and a third user"
read -r A_ID A <<<"$(signup a)"
read -r B_ID B <<<"$(signup b)"
read -r _ THIRD <<<"$(signup c)"
echo "A $A_ID"
echo "B $B_ID"
NOTE="demo-note-$(openssl rand -hex 6)"

echo "## B opens a wallet"
expect 200 "$(get "$B" /api/v1/wallets/me)"

echo "## loan-service pays a 50,000.00 loan to A"
SECRET=$(sed -n 's/^LOAN_SERVICE_CLIENT_SECRET=//p' deploy/local/.env)
LOAN_TOKEN=$(in_network "user = \"loan-service:$SECRET\"" -X POST \
  http://identity-service:8081/internal/v1/service-tokens | field accessToken)
[[ -n "$LOAN_TOKEN" ]] || fail "no service token"
LOAN=$(cat /proc/sys/kernel/random/uuid)
disburse() {
  in_network "header = \"Authorization: Bearer $LOAN_TOKEN\"" -H "$JSON" -H "Idempotency-Key: loan-$LOAN" \
    -d "{\"loanId\":\"$LOAN\",\"customerId\":\"$A_ID\",\"amount\":50000.00,\"currency\":\"LKR\"}" \
    http://payment-service:8084/internal/v1/disbursements
}
DISBURSED=$(disburse); expect 201 "$DISBURSED"
balances 50000.00 0.00
echo "## A's own token cannot disburse, not even to A"
expect 403 "$(in_network "header = \"Authorization: Bearer $A\"" -H "$JSON" -H "Idempotency-Key: mine-$LOAN" \
  -d "{\"loanId\":\"$(cat /proc/sys/kernel/random/uuid)\",\"customerId\":\"$A_ID\",\"amount\":50000.00,\"currency\":\"LKR\"}" \
  http://payment-service:8084/internal/v1/disbursements)"
balances 50000.00 0.00
expect 404 "$(curl -sS -w '\n%{http_code}' -X POST $BASE/internal/v1/disbursements)"

echo "## A pays B 10,000.00, then sends the same request again"
KEY="demo-$(date +%s)"
FIRST=$(pay "$KEY" "$B_ID" 10000.00); expect 201 "$FIRST"
REPLAY=$(pay "$KEY" "$B_ID" 10000.00); expect 201 "$REPLAY"
[[ "$REPLAY" == "$FIRST" ]] || fail "the replay answered differently"
PAYMENT_ID=$(field paymentId <<<"${FIRST%$'\n'*}")
balances 40000.00 10000.00

echo "## what is refused"
expect 422 "$(pay "$KEY" "$B_ID" 10001.00)"          # IDEMPOTENCY_KEY_REUSED
expect 422 "$(pay "$KEY-big" "$B_ID" 200000.00)"     # INSUFFICIENT_FUNDS
expect 422 "$(pay "$KEY-self" "$A_ID" 1.00)"         # SELF_TRANSFER
balances 40000.00 10000.00

echo "## only the sender and recipient can read the payment"
expect 200 "$(get "$B" "/api/v1/payments/$PAYMENT_ID")"
expect 403 "$(get "$THIRD" "/api/v1/payments/$PAYMENT_ID")"

echo "## the same loan again"
AGAIN=$(disburse); expect 201 "$AGAIN"
[[ "$AGAIN" == "$DISBURSED" ]] || fail "the repeat answered differently"
balances 40000.00 10000.00

echo "## notifications arrive"
for _ in $(seq 20); do
  MINE=$(get "$A" /api/v1/notifications/me)
  [[ "$MINE" == *LOAN_DISBURSED* && "$MINE" == *PAYMENT_SENT* ]] && break
  sleep 0.5
done
[[ "$MINE" == *LOAN_DISBURSED* && "$MINE" == *PAYMENT_SENT* ]] || fail "A was not notified"
[[ "$(get "$B" /api/v1/notifications/me)" == *PAYMENT_RECEIVED* ]] || fail "B was not notified"
echo "A: LOAN_DISBURSED, PAYMENT_SENT; B: PAYMENT_RECEIVED"

echo "## payments do not depend on notification-service"
"${C[@]}" stop notification-service
TIMED=$(curl -sS -w '\n%{http_code} %{time_total}' -H "Authorization: Bearer $A" -H "$JSON" \
  -H "Idempotency-Key: $KEY-down" \
  -d "{\"recipientCustomerId\":\"$B_ID\",\"amount\":1000.00,\"currency\":\"LKR\",\"note\":\"$NOTE\"}" \
  $BASE/api/v1/payments)
read -r CODE SECONDS_TAKEN <<<"${TIMED##*$'\n'}"
expect 201 "${TIMED%$'\n'*}"$'\n'"$CODE"
echo "answered in ${SECONDS_TAKEN}s"
awk -v s="$SECONDS_TAKEN" 'BEGIN { exit !(s < 2) }' || fail "slower than 2 s"
for _ in $(seq 20); do
  "${C[@]}" logs payment-service | grep -q 'Notification dropped' && break
  sleep 0.5
done
"${C[@]}" logs payment-service | grep 'Notification dropped' | tail -2
"${C[@]}" start notification-service
"${C[@]}" up -d --wait
balances 39000.00 11000.00

echo "## logs"
"${C[@]}" logs payment-service | grep -E 'Payment posted|Disbursement posted' | tail -3
echo "lines with the payment note: $("${C[@]}" logs payment-service notification-service api-gateway postgres \
  | grep -c "$NOTE" || true)"

echo "## ledger"
./scripts/check-ledger.sh

"${C[@]}" down
