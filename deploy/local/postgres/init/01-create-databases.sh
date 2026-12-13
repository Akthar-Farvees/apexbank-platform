#!/usr/bin/env bash
# Usage: run by the postgres image from /docker-entrypoint-initdb.d, on an empty data volume only.
# Creates one database and one owner per service from the *_DB_PASSWORD variables, so that each
# user can connect to its own database and no other.
set -euo pipefail

services=(identity customer loan payment notification)

# Check everything first, so a missing variable does not leave a half-initialised server.
for service in "${services[@]}"; do
  variable="${service^^}_DB_PASSWORD"
  if [[ -z "${!variable:-}" ]]; then
    echo "$variable is not set" >&2
    exit 1
  fi
done

run_sql() {
  psql --quiet -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres "$@"
}

for service in "${services[@]}"; do
  name="${service}_db"
  user="${service}_user"
  # \getenv keeps the password out of the process arguments.
  run_sql -v db="$name" -v user="$user" -v variable="${service^^}_DB_PASSWORD" <<'SQL'
\getenv password :variable
CREATE ROLE :"user" LOGIN PASSWORD :'password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE DATABASE :"db" OWNER :"user";
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
SQL
done

# The maintenance databases are open to every role by default.
run_sql <<'SQL'
REVOKE CONNECT, TEMPORARY ON DATABASE postgres FROM PUBLIC;
REVOKE CONNECT, TEMPORARY ON DATABASE template1 FROM PUBLIC;
SQL
