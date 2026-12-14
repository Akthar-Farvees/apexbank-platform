#!/usr/bin/env bash
# Downloads the Maven distribution for CI, which has failed on runners before. Tries Maven Central's two host
# names, then Google's mirror of Central, three times over. mvnw checks the checksum whatever the source.
# When a fallback works, MVNW_REPOURL is exported to the later steps through GITHUB_ENV.
set -euo pipefail

central=$(sed -n 's/^distributionUrl=//p' .mvn/wrapper/maven-wrapper.properties | tr -d '\r')
for wait in 10 30 0; do
  for repo in '' https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
    if MVNW_REPOURL="$repo" ./mvnw -B -v; then
      # The wrapper's install directory depends on the URL, so later steps must use the same one.
      echo "MVNW_REPOURL=$repo" >> "$GITHUB_ENV"
      exit 0
    fi
    url=$central
    [[ -z $repo ]] || url=$repo/${central#*/maven2/}
    echo "Maven download failed from $url; HTTP status and server address:"
    curl -sS -o /dev/null -w '%{http_code} %{remote_ip}\n' -I "$url" || true
  done
  (( wait > 0 )) || break
  echo "All sources failed, retrying in $wait s"
  sleep "$wait"
done
exit 1
