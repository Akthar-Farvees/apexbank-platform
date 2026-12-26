#!/usr/bin/env bash
# Decides which services need their image built and scanned. Plain git, no third-party filter action.
#
#   EVENT_NAME  github.event_name
#   BASE_SHA    commit to compare with: the pull request's base, or the previous head of the pushed branch
#   HEAD_SHA    commit under test
#   GITHUB_OUTPUT (set by Actions) receives:
#     services=["identity-service",...]   JSON array, for a matrix
#     any=true|false
#
# All services: a change to common/, metrics/, the parent pom.xml, .mvn/, .dockerignore, .trivyignore, the base image pin file
# (deploy/base-images/, which Dependabot updates), this script, the
# scan scripts or the workflow, or any case where the base is unknown (new branch, scheduled run, shallow clone).
# One service: a change under services/<name>/ (which includes its Dockerfile and pom.xml).
set -euo pipefail

event=${EVENT_NAME:-}
base=${BASE_SHA:-}
head=${HEAD_SHA:-HEAD}
output=${GITHUB_OUTPUT:-/dev/stdout}

cd "$(git rev-parse --show-toplevel)"

# Every directory under services/ with a Dockerfile is a service that gets an image.
mapfile -t all_services < <(for dockerfile in services/*/Dockerfile; do basename "$(dirname "$dockerfile")"; done | sort)
if [[ ${#all_services[@]} -eq 0 ]]; then
  echo "::error::No services/*/Dockerfile found" >&2
  exit 1
fi

selected=()
reason=""

if [[ $event == schedule || -z $base || $base =~ ^0+$ ]] || ! git cat-file -e "${base}^{commit}" 2>/dev/null; then
  selected=("${all_services[@]}")
  reason="no usable base commit (event: ${event:-none}), so every service"
else
  # Three dots: what this branch changed since it left the base, not what the base gained meanwhile.
  # A push uses two dots in effect, because the base is an ancestor of the head.
  mapfile -t files < <(git diff --name-only "${base}...${head}" --)
  everything=false
  declare -A hit=()
  for file in "${files[@]}"; do
    case $file in
      common/* | metrics/* | pom.xml | .mvn/* | .dockerignore | .trivyignore | deploy/base-images/* | scripts/base-images.py | .github/workflows/ci.yml | scripts/ci-changes.sh | scripts/ci-trivy.sh | scripts/ci-jars.sh)
        everything=true
        ;;
      services/*/*)
        name=${file#services/}
        name=${name%%/*}
        hit[$name]=1
        ;;
    esac
  done
  if [[ $everything == true ]]; then
    selected=("${all_services[@]}")
    reason="a shared file changed (common/, metrics/, parent pom.xml, .mvn/, build or scan setup)"
  else
    for service in "${all_services[@]}"; do
      [[ -n ${hit[$service]:-} ]] && selected+=("$service")
    done
    reason="${#files[@]} changed file(s) compared with ${base:0:7}"
  fi
fi

if [[ ${#selected[@]} -gt 0 ]]; then
  json=$(printf '"%s",' "${selected[@]}")
  json="[${json%,}]"
  any=true
else
  json="[]"
  any=false
fi

{
  echo "services=$json"
  echo "any=$any"
} >> "$output"
echo "Images to build: $json ($reason)" >&2
