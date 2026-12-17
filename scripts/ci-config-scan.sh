#!/usr/bin/env bash
# Misconfiguration scan of the Dockerfiles (Trivy) and deploy/local/docker-compose.yml (scripts/ci-check-compose.py,
# because Trivy cannot read Compose files). Fails on any HIGH or CRITICAL finding. Needs TRIVY_IMAGE,
# TRIVY_CACHE_DIR and TRIVY_OUT_DIR (see ci-trivy.sh). Also runs locally from the repository root.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
status=0

# --skip-check-update: the checks built into the pinned Trivy version are used, so the result does not change
# from one day to the next. Trivy logs an ERROR line saying so; it is expected. --include-non-failures puts the
# passed checks in the report, which shows that the Dockerfiles were really scanned.
./scripts/ci-trivy.sh config --skip-check-update --severity HIGH,CRITICAL --exit-code 1 \
  --ignorefile /work/.trivyignore --skip-dirs '**/node_modules,**/target,docs-preview,newman' \
  --include-non-failures --format json --output /out/config.json . || status=1

# A scan that found no Dockerfile would pass for the wrong reason.
python3 -I - "$TRIVY_OUT_DIR/config.json" <<'PY' || status=1
import json, sys
targets = [r["Target"] for r in json.load(open(sys.argv[1])).get("Results", []) if r.get("Type") == "dockerfile"]
expected = 7  # the six services and the base image pin file (deploy/base-images/Dockerfile)
print(f"Trivy scanned {len(targets)} Dockerfile(s): {', '.join(sorted(targets))}")
if len(targets) < expected:
    print(f"::error::Expected {expected} Dockerfiles, Trivy scanned {len(targets)}")
    sys.exit(1)
PY

# Human-readable findings in the log (the JSON above is the gate)
./scripts/ci-trivy.sh config --skip-check-update --severity HIGH,CRITICAL --ignorefile /work/.trivyignore \
  --skip-dirs '**/node_modules,**/target,docs-preview,newman' --format table . || true

docker compose -f deploy/local/docker-compose.yml config --no-interpolate --format json \
  | python3 -I scripts/ci-check-compose.py || status=1

exit "$status"
