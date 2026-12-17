#!/usr/bin/env bash
# Usage: scripts/build-images.sh [service...]
# Builds the Spring Boot jars with Maven (tests skipped: `./mvnw -B -q package -DskipTests` is for the image, run
# `./mvnw -B verify` to test), then builds the Compose images from them: `scripts/compose.sh build`. The Dockerfiles do not
# run Maven; they copy services/<service>/target/<service>-*.jar. With no argument all six services are built.
# Needs deploy/local/.env (scripts/init-local-env.sh), because Compose reads it. Run from anywhere.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

all=(api-gateway identity-service customer-service loan-service payment-service notification-service)
services=("$@")
[[ ${#services[@]} -gt 0 ]] || services=("${all[@]}")
for service in "${services[@]}"; do
  [[ " ${all[*]} " == *" $service "* ]] || { echo "Unknown service: $service (one of: ${all[*]})" >&2; exit 2; }
done
[[ -f deploy/local/.env ]] || { echo "deploy/local/.env not found: run scripts/init-local-env.sh" >&2; exit 2; }

# -C: fail on a wrong checksum, as in CI. -am: the modules that the services need (common).
modules=$(printf 'services/%s,' "${services[@]}")
./mvnw -B -q -C -pl "${modules%,}" -am package -DskipTests

# The Dockerfile copies target/<service>-*.jar into the image: exactly one such file must exist. A leftover jar
# of an older version would make the COPY fail, or worse, be the one that is used.
for service in "${services[@]}"; do
  jars=(services/"$service"/target/"$service"-*.jar)
  if [[ ${#jars[@]} -ne 1 || ! -f ${jars[0]} ]]; then
    echo "Expected exactly one services/$service/target/$service-*.jar, found: ${jars[*]}" >&2
    echo "Delete the stale one (or run ./mvnw clean) and run this script again." >&2
    exit 1
  fi
done

# The base image is the one in deploy/base-images/Dockerfile (scripts/compose.sh passes it as BASE_IMAGE)
./scripts/compose.sh build "${services[@]}"
