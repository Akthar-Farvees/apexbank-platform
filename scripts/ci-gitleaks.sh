#!/usr/bin/env bash
# Usage: GITLEAKS_IMAGE=<image@sha256:...> REPORT_DIR=<dir> [BASE_SHA=<sha> HEAD_SHA=<sha>] scripts/ci-gitleaks.sh
# Scans the commits BASE_SHA..HEAD_SHA, or the full history when neither is set, with .gitleaks.toml.
# Writes REPORT_DIR/gitleaks.sarif. Secrets are redacted in the output and in the report.
# Exit status: 0 no leaks, 1 leaks found (or Gitleaks failed), 2 the scan was not complete.
#
# Gitleaks exits 0 after "0 commits scanned" when git fails inside it, so this script fails closed:
# the commits must exist here, and Gitleaks must not log an error.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

: "${GITLEAKS_IMAGE:?}" "${REPORT_DIR:?}"
mkdir -p "$REPORT_DIR"
rm -f "$REPORT_DIR/gitleaks.sarif"

incomplete() { echo "secret scan incomplete: $*" >&2; rm -f "$REPORT_DIR/gitleaks.sarif"; exit 2; }

log_opts=()
if [[ -n "${BASE_SHA:-}${HEAD_SHA:-}" ]]; then
  range="${BASE_SHA:?}..${HEAD_SHA:?}"
  log_opts=(--log-opts="$range")
else
  range=--all
  [[ "$(git rev-parse --is-shallow-repository)" == false ]] || incomplete "shallow clone, fetch the full history"
fi
commits="$(git rev-list --count "$range")" || incomplete "unknown commits in $range"
(( commits > 0 )) || incomplete "no commits in $range"
echo "scanning $range ($commits commits)"

log="$REPORT_DIR/gitleaks.log"
status=0
# Only .git and the config are mounted, read-only, with no network. safe.directory is needed because
# the mount point is not owned by the user the container runs as.
docker run --rm --network none --cap-drop ALL --security-opt no-new-privileges \
  --user "$(id -u):$(id -g)" \
  -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0=/repo \
  -v "$PWD/.git:/repo/.git:ro" -v "$PWD/.gitleaks.toml:/repo/.gitleaks.toml:ro" \
  -v "$(cd "$REPORT_DIR" && pwd):/out" \
  "$GITLEAKS_IMAGE" git /repo --config /repo/.gitleaks.toml --redact --verbose --no-banner --no-color \
  --report-format sarif --report-path /out/gitleaks.sarif ${log_opts[@]+"${log_opts[@]}"} 2>&1 |
  tee "$log" || status=$?

! grep -qE '(^| )ERR ' "$log" || incomplete "Gitleaks logged an error"
[[ -s "$REPORT_DIR/gitleaks.sarif" ]] || incomplete "no report was written"
# Tells the workflow that the report is complete and may be uploaded.
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then echo "report=true" >> "$GITHUB_OUTPUT"; fi
exit "$status"
