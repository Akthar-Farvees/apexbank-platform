#!/usr/bin/env bash
# Usage: scripts/ci-check-no-secrets.sh <file-or-directory>...
# Fails (exit 1) if any file below the given paths contains a secret of the local stack:
#   - the value of any *_PASSWORD or *_SECRET variable in deploy/local/.env
#   - any line of the JWT private key, or a PEM private key header
#   - a JWT (three base64url parts starting with "eyJ") or an Authorization header value
# CI runs it before uploading Compose logs and Newman reports, so that an artifact that leaks a secret is
# never published. It prints only file names and the kind of match, never the matched text.
# Exit status: 0 nothing found, 1 a secret found, 2 the check could not run.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

env_file=deploy/local/.env
private_key=deploy/local/secrets/jwt-private.pem
(( $# > 0 )) || { echo "Usage: $0 <file-or-directory>..." >&2; exit 2; }
[[ -f $env_file ]] || { echo "$env_file not found" >&2; exit 2; }
for path in "$@"; do
  [[ -e $path ]] || { echo "$path not found" >&2; exit 2; }
done

# Exact strings. The pattern file is private (umask 077), removed on exit, and never printed.
umask 077
fixed="$(mktemp)"
trap 'rm -f "$fixed"' EXIT
sed -n -E 's/^[A-Z0-9_]+_(PASSWORD|SECRET)=(.+)$/\2/p' "$env_file" > "$fixed"
if [[ -f $private_key ]]; then
  grep -v -e '^-----' -e '^[[:space:]]*$' "$private_key" >> "$fixed" || true
fi
# A guard with no patterns would pass everything.
(( $(wc -l < "$fixed") >= 8 )) || { echo "Too few secret values to check against: is $env_file complete?" >&2; exit 2; }

found=0
report() {
  echo "SECRET FOUND ($1) in: $2" >&2
  found=1
}

# -F: fixed strings, -f: patterns from a file, -l: file names only, -r: recurse, -a: binary files too.
while IFS= read -r file; do report "value from .env or the JWT key" "$file"; done \
  < <(grep -rlaFf "$fixed" -- "$@" || true)
while IFS= read -r file; do report "PEM private key" "$file"; done \
  < <(grep -rlaE -e '-----BEGIN [A-Z ]*PRIVATE KEY-----' -- "$@" || true)
while IFS= read -r file; do report "JWT" "$file"; done \
  < <(grep -rlaE -e 'eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*' -- "$@" || true)
while IFS= read -r file; do report "Authorization header value" "$file"; done \
  < <(grep -rlaiE -e 'authorization["'"'"']?[:=] *"?(bearer|basic) +[A-Za-z0-9._~+/=-]{8,}' -- "$@" || true)

if (( found != 0 )); then
  echo "Refusing to publish: remove the leak first." >&2
  exit 1
fi
echo "No secret values found in: $*"
