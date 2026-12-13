#!/usr/bin/env bash
# Usage: scripts/gen-jwt-keys.sh [--force]
# Creates the local RSA 2048 key pair for signing JWTs in deploy/local/secrets/ (git-ignored):
#   jwt-private.pem (PKCS#8, mode 600) and jwt-public.pem (X.509).
# Existing keys are kept unless --force is given.
set -euo pipefail

force=false
case "${1:-}" in
  "") ;;
  --force) force=true ;;
  *) echo "Usage: $0 [--force]" >&2; exit 2 ;;
esac

secrets_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)/deploy/local/secrets"
private_key="$secrets_dir/jwt-private.pem"
public_key="$secrets_dir/jwt-public.pem"

if [[ "$force" == false && ( -e "$private_key" || -e "$public_key" ) ]]; then
  echo "Keys already exist in $secrets_dir. Use --force to replace them." >&2
  exit 1
fi

umask 077
mkdir -p "$secrets_dir"
chmod 700 "$secrets_dir"
# Remove first, so that --force cannot inherit looser permissions from an old file.
rm -f "$private_key" "$public_key"
openssl genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$private_key"
openssl pkey -in "$private_key" -pubout -out "$public_key"
chmod 600 "$private_key"
chmod 644 "$public_key"

echo "Created $private_key and $public_key"
