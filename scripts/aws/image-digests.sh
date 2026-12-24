#!/usr/bin/env bash
# Usage: scripts/aws/image-digests.sh
# Writes infra/main/images.auto.tfvars.json (git-ignored) with the digest of the newest image of each service that CI
# published from main. CI publishes only changed services, tagged with the commit SHA, so each service's newest image
# is the one of the latest commit of origin/main that has a tag. Fetch first: git fetch origin main.
# Reads public GHCR packages with an anonymous pull token. Needs curl, git and python3.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

registry=https://ghcr.io
owner=akthar-farvees
out=infra/main/images.auto.tfvars.json
services=(api-gateway identity-service customer-service loan-service payment-service notification-service)
accept='application/vnd.oci.image.index.v1+json,application/vnd.oci.image.manifest.v1+json'
accept+=',application/vnd.docker.distribution.manifest.list.v2+json,application/vnd.docker.distribution.manifest.v2+json'

for tool in curl git python3; do
  command -v "$tool" > /dev/null || { echo "$tool not found" >&2; exit 2; }
done

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

git rev-list origin/main > "$work/commits"

fetch() { curl --fail --silent --show-error --max-time 30 --proto '=https' "$@"; }

pairs=()
for service in "${services[@]}"; do
  repository="$owner/apexbank-$service"
  token="$(fetch "$registry/token?scope=repository:$repository:pull" \
    | python3 -I -c 'import json, sys; print(json.load(sys.stdin)["token"])')"
  auth="Authorization: Bearer $token"

  # All tags, following the registry's "next" links
  : > "$work/tags"
  next="/v2/$repository/tags/list?n=1000"
  while [[ -n "$next" ]]; do
    fetch -H "$auth" -D "$work/headers" -o "$work/page" "$registry$next"
    python3 -I -c 'import json, sys; print(*(json.load(sys.stdin).get("tags") or []), sep="\n")' \
      < "$work/page" >> "$work/tags"
    next="$(sed -n 's/^[Ll]ink: *<\([^>]*\)>.*rel="next".*/\1/p' "$work/headers")"
  done

  # The first commit, newest first, that is also a tag
  tag="$(awk 'NR == FNR { published[$1] = 1; next } $1 in published { print $1; exit }' "$work/tags" "$work/commits")"
  [[ -n "$tag" ]] || { echo "$service: no image tagged with a commit of origin/main" >&2; exit 1; }

  fetch -H "$auth" -H "Accept: $accept" --head -o "$work/headers" "$registry/v2/$repository/manifests/$tag"
  digest="$(tr -d '\r' < "$work/headers" | awk 'tolower($1) == "docker-content-digest:" { print $2 }')"
  [[ "$digest" =~ ^sha256:[0-9a-f]{64}$ ]] || { echo "$service: no digest for tag $tag" >&2; exit 1; }

  echo "$service: commit ${tag:0:7}, $digest"
  pairs+=("$service=$digest")
done

python3 -I -c '
import json, sys
print(json.dumps({"image_digests": dict(a.split("=", 1) for a in sys.argv[1:])}, indent=2))
' "${pairs[@]}" > "$work/out.json"
cp "$work/out.json" "$out"
echo "wrote $out"
