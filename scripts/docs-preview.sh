#!/usr/bin/env bash
# Renders each API contract in contracts/openapi/ to docs-preview/<name>.html with the Redocly CLI. Needs
# Docker. The container has no network and can write only to the output folder.
set -euo pipefail
cd "$(dirname "$0")/.."

IMAGE=redocly/cli:2.92.0@sha256:aaf86a4f4901bbf97d02c96966caba44b7d10da8e1185cac13d05067e16b5e07
out=docs-preview
mkdir -p "$out"

for spec in contracts/openapi/*.yaml; do
  name=$(basename "$spec" .yaml)
  docker run --rm --network none --user "$(id -u):$(id -g)" \
    -e HOME=/tmp -e REDOCLY_TELEMETRY=off -e REDOCLY_SUPPRESS_UPDATE_NOTICE=true \
    -v "$PWD/contracts:/spec/contracts:ro" -v "$PWD/$out:/spec/$out" -w /spec \
    "$IMAGE" build-docs "$spec" -o "$out/$name.html"
done
echo "Rendered into $out/:"
ls "$out"
