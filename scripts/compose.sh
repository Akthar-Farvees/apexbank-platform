#!/usr/bin/env bash
# Usage: scripts/compose.sh <docker compose arguments>        for example: scripts/compose.sh up -d --wait
# `docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env <arguments>`, with the base image
# references (BASE_IMAGE, POSTGRES_IMAGE) taken from deploy/base-images/Dockerfile, the only place they are pinned.
# Compose has no default for them, so that no stale image is ever used. Variables that are already set win, which is
# how CI passes the ECR Public mirror (docs/ci/containers.md). Run from anywhere.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

while IFS='=' read -r name value; do
  # The environment wins over the pin file
  [[ -n ${!name:-} ]] || export "$name=$value"
done < <(python3 -I scripts/base-images.py env)

exec docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env "$@"
