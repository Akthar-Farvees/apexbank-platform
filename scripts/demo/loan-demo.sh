#!/usr/bin/env bash
# Usage: ./scripts/demo/loan-demo.sh
# Shows loan decisions, payout into the wallet, idempotent applications, ownership, recovery after
# payment-service was down, notifications and a balanced ledger. Needs Docker and deploy/local/.env
# (scripts/init-local-env.sh). Builds and starts the Compose stack, and stops it at the end; the database
# volume is kept. If a step fails the script exits non-zero and leaves the stack running, to look at.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

C=(docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env)
BASE=http://localhost:8080
PASSWORD="Demo-1-$(openssl rand -hex 12)"   # throwaway accounts, new on every run
JSON='Content-Type: application/json'
RUN=$(date +%s)                             # NICs are new on every run: a NIC can be verified only once
PURPOSE="demo-purpose-$(openssl rand -hex 6)"

field() { sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
fail() { echo "FAILED: $*" >&2; exit 1; }
expect() {   # $1 = status code, $2 = response with the code on its last line
  printf '%s\n' "${2%$'\n'*}  -> ${2##*$'\n'}"
  [[ "${2##*$'\n'}" == "$1" ]] || fail "expected $1"
}
has() {   # $1 = response, then texts it must contain
  local response=$1; shift
  local wanted
  for wanted in "$@"; do
    [[ "$response" == *"$wanted"* ]] || fail "expected $wanted"
  done
}
signup() {   # $1 = name; prints an access token
  local email token
  email="$1-$RUN@example.com"
  curl -sS -o /dev/null -H "$JSON" -d "{\"email\":\"$email\",\"password\":\"$PASSWORD\",\"fullName\":\"Demo\"}" \
    $BASE/api/v1/auth/register
  token=$(curl -sS -H "$JSON" -d "{\"email\":\"$email\",\"password\":\"$PASSWORD\"}" \
    $BASE/api/v1/auth/login | field accessToken)
  [[ -n "$token" ]] || fail "registration or login of $1"
  echo "$token"
}
get() {   # $1 = token, $2 = path
  curl -sS -w '\n%{http_code}' -H "Authorization: Bearer $1" "$BASE$2"
}
verify() {   # $1 = token, $2 = NIC: saves a profile and passes KYC
  curl -sS -o /dev/null -X PUT -H "Authorization: Bearer $1" -H "$JSON" \
    -d "{\"fullName\":\"Demo Customer\",\"phone\":\"+94771234567\",\"nic\":\"$2\",\"address\":\"12 Temple Road\"}" \
    $BASE/api/v1/customers/me
  has "$(curl -sS -H "Authorization: Bearer $1" -H "$JSON" -d "{\"documentType\":\"NIC\",\"documentNumber\":\"$2\"}" \
    $BASE/api/v1/customers/me/kyc)" VERIFIED
}
apply() {   # $1 = token, $2 = Idempotency-Key, $3 = amount, $4 = term
  curl -sS -w '\n%{http_code}' -H "Authorization: Bearer $1" -H "$JSON" -H "Idempotency-Key: $2" \
    -d "{\"amount\":$3,\"termMonths\":$4,\"purpose\":\"$PURPOSE\"}" $BASE/api/v1/loans
}
balance() {   # $1 = token
  get "$1" /api/v1/wallets/me | sed -n 's/.*"balance":\([0-9.]*\).*/\1/p'
}

./scripts/build-images.sh   # Maven jars, then the Docker images (the Dockerfiles do not run Maven)
"${C[@]}" up -d --wait
"${C[@]}" restart api-gateway && "${C[@]}" up -d --wait   # clears the in-memory rate limits

echo "## register A, B, C and D; A, C and D pass KYC"
A=$(signup a); B=$(signup b); THIRD=$(signup c); D=$(signup d)
verify "$A" "20$RUN"
verify "$THIRD" "19$RUN"
verify "$D" "18$RUN"

echo "## A applies for 50,000.00 over 6 months"
FIRST=$(apply "$A" "a-$RUN" 50000.00 6); expect 201 "$FIRST"
has "$FIRST" '"decision":"APPROVED"' '"status":"DISBURSED"' '"totalRepayable":54500.00' '"monthlyInstallment":9083.33'
LOAN_ID=$(field loanId <<<"${FIRST%$'\n'*}")
echo "A's wallet: $(balance "$A")"
[[ "$(balance "$A")" == 50000.00 ]] || fail "expected 50000.00"

echo "## the same key again, then the same key with another amount"
REPLAY=$(apply "$A" "a-$RUN" 50000.00 6); expect 201 "$REPLAY"
[[ "$REPLAY" == "$FIRST" ]] || fail "the replay answered differently"
expect 422 "$(apply "$A" "a-$RUN" 50001.00 6)"
[[ "$(balance "$A")" == 50000.00 ]] || fail "paid twice"

echo "## rejections"
SECOND=$(apply "$A" "a2-$RUN" 6000.00 6); expect 201 "$SECOND"
has "$SECOND" '"decision":"REJECTED"' EXISTING_ACTIVE_LOAN
NOKYC=$(apply "$B" "b-$RUN" 50000.00 6); expect 201 "$NOKYC"
has "$NOKYC" '"decision":"REJECTED"' KYC_NOT_VERIFIED
SMALL=$(apply "$THIRD" "c-$RUN" 4999.99 6); expect 201 "$SMALL"
has "$SMALL" '"decision":"REJECTED"' AMOUNT_OUT_OF_RANGE
expect 400 "$(apply "$THIRD" "c2-$RUN" 50000.00 25)"
expect 400 "$(apply "$THIRD" "c3-$RUN" 10000000.01 6)"

echo "## B cannot read A's loan"
expect 403 "$(get "$B" "/api/v1/loans/$LOAN_ID")"

echo "## D applies while payment-service is down"
"${C[@]}" stop payment-service
PENDING=$(apply "$D" "d-$RUN" 50000.00 6); expect 201 "$PENDING"
has "$PENDING" '"decision":"APPROVED"' '"status":"DISBURSEMENT_PENDING"'
D_LOAN=$(field loanId <<<"${PENDING%$'\n'*}")

echo "## payment-service comes back; the retry job runs every 30 s"
"${C[@]}" start payment-service
started=$(date +%s)
until [[ "$(get "$D" "/api/v1/loans/$D_LOAN")" == *'"status":"DISBURSED"'* ]]; do
  (( $(date +%s) - started < 90 )) || fail "not disbursed within 90 s"
  sleep 3
done
echo "DISBURSED after $(( $(date +%s) - started )) s"
echo "D's wallet: $(balance "$D")"
[[ "$(balance "$D")" == 50000.00 ]] || fail "expected 50000.00"
HISTORY=$(get "$D" /api/v1/wallets/me/transactions)
has "$HISTORY" '"totalElements":1' "$D_LOAN"
echo "one ledger entry, for this loan"

echo "## A's notifications"
for _ in $(seq 20); do
  MINE=$(get "$A" /api/v1/notifications/me)
  [[ "$MINE" == *LOAN_APPROVED* && "$MINE" == *LOAN_DISBURSED* ]] && break
  sleep 0.5
done
has "$MINE" LOAN_APPROVED LOAN_DISBURSED
echo "LOAN_APPROVED, LOAN_DISBURSED"

echo "## logs"
"${C[@]}" logs loan-service | grep -E 'Loan decided|Disbursement |Retrying' | tail -6
echo "lines with the purpose: $("${C[@]}" logs loan-service notification-service api-gateway postgres \
  | grep -c "$PURPOSE" || true)"

echo "## ledger"
./scripts/check-ledger.sh

"${C[@]}" down
