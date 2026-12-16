#!/usr/bin/env bash
# Runs Trivy from its pinned container image, never from trivy-action or setup-trivy (docs/ci/containers.md).
#
#   TRIVY_IMAGE      required, ghcr.io/aquasecurity/trivy:<version>@sha256:<digest>
#   TRIVY_CACHE_DIR  required, host directory for the vulnerability DB, Java DB and checks (kept between runs)
#   TRIVY_OUT_DIR    required, host directory for reports and image tarballs
#   usage: scripts/ci-trivy.sh <trivy arguments>
# The repository is mounted read-only at /work; paths in the arguments are relative to it, or under /out.
# No Docker socket is mounted: images are scanned from `docker save` tarballs in TRIVY_OUT_DIR.
set -euo pipefail

: "${TRIVY_IMAGE:?TRIVY_IMAGE is required}"
: "${TRIVY_CACHE_DIR:?TRIVY_CACHE_DIR is required}"
: "${TRIVY_OUT_DIR:?TRIVY_OUT_DIR is required}"
[[ $TRIVY_IMAGE =~ ^ghcr\.io/aquasecurity/trivy:[0-9]+\.[0-9]+\.[0-9]+@sha256:[0-9a-f]{64}$ ]] \
  || { echo "::error::TRIVY_IMAGE must be ghcr.io/aquasecurity/trivy:<version>@sha256:<digest>" >&2; exit 2; }

mkdir -p "$TRIVY_CACHE_DIR" "$TRIVY_OUT_DIR"
repo_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)

# The runner's own user, so that the cache and the reports belong to it. No capabilities, no new privileges.
exec docker run --rm \
  --user "$(id -u):$(id -g)" \
  --cap-drop ALL --security-opt no-new-privileges \
  --volume "$repo_root:/work:ro" \
  --volume "$TRIVY_CACHE_DIR:/cache" \
  --volume "$TRIVY_OUT_DIR:/out" \
  --workdir /work \
  --env TRIVY_CACHE_DIR=/cache \
  --env TRIVY_DISABLE_TELEMETRY=true \
  --env TRIVY_NO_PROGRESS=true \
  "$TRIVY_IMAGE" "$@"
