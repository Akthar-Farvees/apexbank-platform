#!/usr/bin/env bash
# Usage: AWS_PROFILE=<profile> scripts/aws/put-secrets.sh [--rotate]
# Generates the secret values and writes them into the empty secrets made by infra/main (run "terraform apply"
# first). A secret that already has a value is left alone, and the script then exits 1; --rotate replaces all of
# them. The values exist only in a temporary folder in memory (/dev/shm) and are never printed or passed as
# command-line arguments.
set -euo pipefail
set +x # tracing would print the values

rotate=false
case "${1:-}" in
  "") ;;
  --rotate) rotate=true ;;
  *) echo "Usage: $0 [--rotate]" >&2; exit 2 ;;
esac

: "${AWS_PROFILE:?set AWS_PROFILE to the profile you signed in with}"
export AWS_REGION=ap-southeast-2
export AWS_PAGER=""

db_host="$(aws rds describe-db-instances --db-instance-identifier apexbank-db \
  --query 'DBInstances[0].Endpoint.Address' --output text)"
if [[ -z "$db_host" || "$db_host" == None ]]; then
  echo "The database apexbank-db has no address yet" >&2
  exit 1
fi

umask 077
work="$(mktemp -d /dev/shm/apexbank-secrets.XXXXXX)"
trap 'rm -rf "$work"' EXIT

kept=0

# wanted <secret name>: whether to write it. Reads the secret's metadata only, never its value.
wanted() {
  [[ "$rotate" == true ]] && return 0
  local answer
  # A failed call must stop the script here: "wanted" runs in a condition, where set -e does not apply
  # shellcheck disable=SC2016 # the backticks are a JMESPath literal
  answer="$(aws secretsmanager describe-secret --secret-id "$1" \
    --query 'contains(to_string(VersionIdsToStages), `AWSCURRENT`)' --output text)" || exit 1
  [[ "$answer" != True ]] && return 0
  echo "kept    $1 (it already has a value)"
  kept=$((kept + 1))
  return 1
}

# put <secret name>: reads the JSON from $work/value.json
put() {
  aws secretsmanager put-secret-value --secret-id "$1" \
    --secret-string "file://$work/value.json" >/dev/null
  rm -f "$work/value.json"
  echo "written $1"
}

# 48 hex characters: safe in JSON, and below the 72 bytes that BCrypt accepts
random_password() { openssl rand -hex 24; }

for service in identity customer loan payment notification; do
  name="apexbank/$service/db"
  wanted "$name" || continue
  # printf is a shell builtin, so the password does not appear in the process list
  printf '{"spring.datasource.url":"jdbc:postgresql://%s:5432/%s_db?sslmode=require","spring.datasource.username":"%s_user","spring.datasource.password":"%s"}' \
    "$db_host" "$service" "$service" "$(random_password)" >"$work/value.json"
  put "$name"
done

# A PEM file as a JSON string body: its lines joined with a literal \n
json_pem() { awk '{ printf "%s\\n", $0 }' "$1"; }

if wanted apexbank/identity/jwt; then
  openssl genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$work/jwt-private.pem"
  openssl pkey -in "$work/jwt-private.pem" -pubout -out "$work/jwt-public.pem"
  printf '{"apexbank.jwt.private-key":"%s","apexbank.jwt.public-key":"%s"}' \
    "$(json_pem "$work/jwt-private.pem")" "$(json_pem "$work/jwt-public.pem")" >"$work/value.json"
  put apexbank/identity/jwt
fi

for service in loan payment; do
  name="apexbank/$service/client"
  wanted "$name" || continue
  printf '{"%s_SERVICE_CLIENT_SECRET":"%s"}' "${service^^}" "$(random_password)" >"$work/value.json"
  put "$name"
done

if [[ "$kept" -gt 0 ]]; then
  echo "$kept secret(s) were not overwritten. Use --rotate to replace all values." >&2
  exit 1
fi
if [[ "$rotate" == true ]]; then
  echo "Rotated. Now run the db-init task again, then restart the services."
fi
