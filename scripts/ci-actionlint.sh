#!/usr/bin/env bash
# Usage: scripts/ci-actionlint.sh [actionlint arguments]      (default: lint .github/workflows/*.yml)
# Downloads the pinned actionlint release from GitHub, checks its SHA-256 against the value below, and runs it.
# No Docker Hub image, no third-party action, no `curl | bash`. actionlint also runs shellcheck over the `run:` steps
# when shellcheck is on the PATH (it is on the runners). Run from anywhere.
#
# To update (docs/ci/README.md): pick a release from https://github.com/rhysd/actionlint/releases, copy the two
# values for linux_amd64 and linux_arm64 from its actionlint_<version>_checksums.txt, and change all three lines below.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

version=1.7.12
sha256_amd64=8aca8db96f1b94770f1b0d72b6dddcb1ebb8123cb3712530b08cc387b349a3d8
sha256_arm64=325e971b6ba9bfa504672e29be93c24981eeb1c07576d730e9f7c8805afff0c6

case "$(uname -m)" in
  x86_64 | amd64) arch=amd64; expected=$sha256_amd64 ;;
  aarch64 | arm64) arch=arm64; expected=$sha256_arm64 ;;
  *) echo "actionlint: no pinned checksum for $(uname -m)" >&2; exit 2 ;;
esac

workdir=$(mktemp -d)
trap 'rm -rf "$workdir"' EXIT
archive="actionlint_${version}_linux_${arch}.tar.gz"
curl --fail --silent --show-error --location --retry 3 --max-time 120 \
  --output "$workdir/$archive" "https://github.com/rhysd/actionlint/releases/download/v${version}/${archive}"

echo "$expected  $workdir/$archive" | sha256sum --check --strict - >&2 \
  || { echo "actionlint: the download does not match the pinned SHA-256; not running it" >&2; exit 1; }

# Only the binary is taken out of the archive
tar --extract --gzip --file "$workdir/$archive" --directory "$workdir" actionlint
"$workdir/actionlint" -version >&2

if [[ $# -eq 0 ]]; then
  set -- -color .github/workflows/*.yml
fi
"$workdir/actionlint" "$@"
