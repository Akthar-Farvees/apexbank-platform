#!/usr/bin/env bash
# Usage: scripts/check-ledger.sh
# Lists ledger transactions that do not have exactly one DEBIT and one CREDIT of equal amount, then
# prints "UNBALANCED: <n>". Needs the Compose postgres service to be running.
# Exit status: 0 when n is 0, 1 when n is above 0, 2 when the check could not run.
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
compose=(docker compose -f "$root/deploy/local/docker-compose.yml" --env-file "$root/deploy/local/.env")

query="
SELECT t.id,
       count(e.id) AS entries,
       coalesce(sum(e.amount) FILTER (WHERE e.direction = 'DEBIT'), 0)  AS debits,
       coalesce(sum(e.amount) FILTER (WHERE e.direction = 'CREDIT'), 0) AS credits
FROM ledger_transaction t
LEFT JOIN ledger_entry e ON e.transaction_id = t.id
GROUP BY t.id
HAVING count(e.id) <> 2
    OR count(*) FILTER (WHERE e.direction = 'DEBIT') <> 1
    OR count(*) FILTER (WHERE e.direction = 'CREDIT') <> 1
    OR coalesce(sum(e.amount) FILTER (WHERE e.direction = 'DEBIT'), 0)
       <> coalesce(sum(e.amount) FILTER (WHERE e.direction = 'CREDIT'), 0)
ORDER BY t.id;
"

if ! rows="$("${compose[@]}" exec -T postgres psql -X -v ON_ERROR_STOP=1 -U postgres -d payment_db \
    --tuples-only --no-align --field-separator=' | ' -c "$query")"; then
  echo "Ledger check could not run (is postgres up, and has payment-service created its tables?)" >&2
  exit 2
fi

count=0
if [[ -n "$rows" ]]; then
  echo "transaction_id | entries | debits | credits"
  echo "$rows"
  count="$(wc -l <<< "$rows")"
fi

echo "UNBALANCED: $count"
(( count == 0 ))
