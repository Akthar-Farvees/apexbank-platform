#!/usr/bin/env bash
# Usage: scripts/init-local-env.sh [--force]
# Creates deploy/local/.env (git-ignored) from .env.example, giving every *_PASSWORD and *_SECRET
# variable its own random value and setting LOCAL_UID and LOCAL_GID to the current user.
# An existing .env is kept unless --force is given.
set -euo pipefail

force=false
case "${1:-}" in
  "") ;;
  --force) force=true ;;
  *) echo "Usage: $0 [--force]" >&2; exit 2 ;;
esac

local_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/deploy/local"
example="$local_dir/.env.example"
env_file="$local_dir/.env"

if [[ -e "$env_file" && "$force" == false ]]; then
  echo "$env_file already exists. Use --force to replace it." >&2
  exit 1
fi

umask 077
tmp="$(mktemp "$local_dir/.env.tmp.XXXXXX")"
trap 'rm -f "$tmp"' EXIT

while IFS= read -r line || [[ -n "$line" ]]; do
  if [[ "$line" =~ ^([A-Z0-9_]+_(PASSWORD|SECRET))= ]]; then
    name="${BASH_REMATCH[1]}"
    # 32 random bytes as 64 hex characters: within BCrypt's 72 bytes and safe in URLs and YAML.
    value="$(openssl rand -hex 32)"
    printf '%s=%s\n' "$name" "$value"
  elif [[ "$line" == LOCAL_UID=* ]]; then
    printf 'LOCAL_UID=%s\n' "$(id -u)"
  elif [[ "$line" == LOCAL_GID=* ]]; then
    printf 'LOCAL_GID=%s\n' "$(id -g)"
  else
    printf '%s\n' "$line"
  fi
done < "$example" > "$tmp"

mv "$tmp" "$env_file"
echo "Created $env_file"
if [[ "$force" == true ]]; then
  echo "An existing Postgres volume still has the old passwords. Recreate it with:"
  echo "  docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env down -v"
fi
