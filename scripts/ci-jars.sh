#!/usr/bin/env bash
# Hands the Spring Boot jars that Maven built and tested from the build-test job to the jobs that build images.
# The images contain exactly these files (docs/ci/containers.md), so no image job runs Maven.
#
#   scripts/ci-jars.sh collect <dir>                    copy services/<s>/target/<s>-*.jar for every service to
#                                                       <dir>/services/<s>/target/, plus <dir>/SHA256SUMS
#   scripts/ci-jars.sh restore <dir> [service...]       check <dir>/SHA256SUMS, copy the jars (all services, or the
#                                                       named ones) back to services/<s>/target/ and check again
# Run from anywhere; paths are relative to the repository root.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

mode=${1:-}
dir=${2:-}
[[ $mode =~ ^(collect|restore)$ && -n $dir ]] || { sed -n '2,10p' "$0" >&2; exit 2; }
shift 2

# The one executable jar of a service. The ".original" file that the repackaging leaves does not match *.jar.
find_jar() {
  local service=$1 root=$2 jars
  jars=("$root"/services/"$service"/target/"$service"-*.jar)
  if [[ ${#jars[@]} -ne 1 || ! -f ${jars[0]} ]]; then
    echo "::error::Expected exactly one $root/services/$service/target/$service-*.jar, found ${#jars[@]}: ${jars[*]}" >&2
    return 1
  fi
  printf '%s\n' "${jars[0]}"
}

all_services() {
  for dockerfile in services/*/Dockerfile; do basename "$(dirname "$dockerfile")"; done | sort
}

case $mode in
  collect)
    mkdir -p "$dir"
    : > "$dir/SHA256SUMS"
    for service in $(all_services); do
      jar=$(find_jar "$service" .)
      jar=${jar#./}
      # A Spring Boot executable jar has the launcher classes and BOOT-INF; a plain jar would not start.
      unzip -l "$jar" 'BOOT-INF/classes/*' > /dev/null 2>&1 || { echo "::error::$jar is not a Spring Boot executable jar" >&2; exit 1; }
      mkdir -p "$dir/services/$service/target"
      cp -p "$jar" "$dir/services/$service/target/"
      sha256sum "$jar" >> "$dir/SHA256SUMS"
    done
    echo "Collected $(wc -l < "$dir/SHA256SUMS") jar(s):"
    cat "$dir/SHA256SUMS"
    ;;
  restore)
    [[ -f $dir/SHA256SUMS ]] || { echo "::error::$dir/SHA256SUMS not found" >&2; exit 1; }
    services=("$@")
    [[ ${#services[@]} -gt 0 ]] || mapfile -t services < <(all_services)
    # The sums are relative to the repository root, so check them from a copy of that layout.
    (cd "$dir" && sha256sum --check --strict --quiet SHA256SUMS) || { echo "::error::Checksum mismatch in $dir" >&2; exit 1; }
    for service in "${services[@]}"; do
      jar=$(find_jar "$service" "$dir")
      mkdir -p "services/$service/target"
      # Never leave an older jar next to the restored one: the Dockerfile copies target/<service>-*.jar.
      find "services/$service/target" -maxdepth 1 -name "$service-*.jar" -delete
      cp -p "$jar" "services/$service/target/"
      grep -F "services/$service/target/" "$dir/SHA256SUMS" | sha256sum --check --strict --quiet \
        || { echo "::error::Restored jar of $service does not match its checksum" >&2; exit 1; }
      echo "Restored services/$service/target/$(basename "$jar")"
    done
    ;;
esac
