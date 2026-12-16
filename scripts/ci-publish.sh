#!/usr/bin/env bash
# Pushes the images that Trivy scanned to GHCR, signs them and attaches their SBOMs (Task 2.7, docs/ci/publish.md).
# Nothing is rebuilt: each image comes from the `docker save` tarball that the images job scanned, and the script
# proves it by comparing the config digest of the scanned tarball with the one the registry holds after the push.
#
#   SERVICES      JSON array of service names, e.g. ["payment-service"]
#   ARTIFACTS     directory with one subdirectory per service: image-<service>/{image.tar,config-digest.txt}
#                 and sbom-<service>/sbom.cdx.json (the artifacts of the images job)
#   OWNER         repository owner (any case; the registry name is lower case)
#   REPOSITORY    owner/repo, as in the signing certificate (GITHUB_REPOSITORY)
#   REVISION      the commit the images were built from (GITHUB_SHA)
#   GITHUB_STEP_SUMMARY  set by Actions: the Markdown file that the job summary is appended to (optional)
# Needs docker (logged in to ghcr.io), cosign and jq. The OIDC variables of the runner must be present
# (permissions: id-token: write) for keyless signing.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

: "${SERVICES:?SERVICES is required}"
: "${ARTIFACTS:?ARTIFACTS is required}"
: "${OWNER:?OWNER is required}"
: "${REPOSITORY:?REPOSITORY is required}"
: "${REVISION:?REVISION is required}"
summary=${GITHUB_STEP_SUMMARY:-/dev/null}

[[ $REVISION =~ ^[0-9a-f]{40}$ ]] || { echo "::error::REVISION must be a full commit SHA" >&2; exit 2; }

owner=${OWNER,,}
issuer=https://token.actions.githubusercontent.com
# The identity of the signing certificate: this workflow file on the main branch of this repository.
identity="https://github.com/${REPOSITORY}/.github/workflows/ci.yml@refs/heads/main"

mapfile -t services < <(jq -r '.[]' <<< "$SERVICES")
[[ ${#services[@]} -gt 0 ]] || { echo "No service to publish."; exit 0; }

{
  echo "### Published images"
  echo
  echo "Each image is the exact one that Trivy scanned: the config digest read back from the registry equals the scanned one."
  echo
} >> "$summary"

for service in "${services[@]}"; do
  [[ $service =~ ^[a-z][a-z0-9-]*$ ]] || { echo "::error::Unexpected service name: $service" >&2; exit 2; }
  image_dir="$ARTIFACTS/image-$service"
  sbom="$ARTIFACTS/sbom-$service/sbom.cdx.json"
  tag="ghcr.io/$owner/apexbank-$service:$REVISION"
  echo "::group::$service"

  [[ -f $image_dir/image.tar && -f $image_dir/config-digest.txt && -f $sbom ]] \
    || { echo "::error::Missing scanned image or SBOM for $service" >&2; exit 1; }

  # 1. The tarball is still what the images job recorded, so it is what Trivy scanned.
  scanned=$(<"$image_dir/config-digest.txt")
  actual=$(python3 -I scripts/ci-image-digest.py "$image_dir/image.tar")
  [[ $scanned =~ ^sha256:[0-9a-f]{64}$ && $actual == "$scanned" ]] \
    || { echo "::error::$service: the tarball ($actual) is not the scanned image ($scanned)" >&2; exit 1; }
  echo "Scanned config digest: $scanned"

  # 2. Load it. The tag inside the tarball is the one that is pushed.
  docker load --input "$image_dir/image.tar" > /dev/null
  docker image inspect "$tag" > /dev/null || { echo "::error::$tag is not in the tarball" >&2; exit 1; }
  revision_label=$(docker image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' "$tag")
  [[ $revision_label == "$REVISION" ]] \
    || { echo "::error::$service: revision label is '$revision_label', not $REVISION" >&2; exit 1; }

  # 3. Push, and take the manifest digest from the registry's answer.
  docker push "$tag"
  digest=$(docker image inspect --format '{{ range .RepoDigests }}{{ println . }}{{ end }}' "$tag" \
    | sed -n "s#^${tag%:*}@\(sha256:[0-9a-f]\{64\}\)\$#\1#p" | head -n 1)
  [[ -n $digest ]] || { echo "::error::$service: no digest for $tag after the push" >&2; exit 1; }
  ref="${tag%:*}@$digest"

  # 4. Proof: the registry's copy has the same config digest as the scanned image.
  pushed=$(docker buildx imagetools inspect --raw "$ref" | jq -r '.config.digest // empty')
  echo "Pushed config digest:  $pushed"
  [[ $pushed == "$scanned" ]] \
    || { echo "::error::$service: pushed image ($pushed) differs from the scanned one ($scanned)" >&2; exit 1; }
  echo "OK: $ref is the scanned image."

  # 5. Sign by digest (keyless) and attach the SBOM as a signed attestation. Never by tag.
  cosign sign --yes "$ref"
  cosign attest --yes --type cyclonedx --predicate "$sbom" "$ref"

  # 6. Check what was just made with the command that docs/ci/publish.md gives everybody else.
  verify_args=(--certificate-identity "$identity" --certificate-oidc-issuer "$issuer")
  cosign verify "${verify_args[@]}" "$ref" > /dev/null
  cosign verify-attestation --type cyclonedx "${verify_args[@]}" "$ref" > /dev/null
  echo "OK: signature and SBOM attestation verify against $identity"
  echo "::endgroup::"

  {
    echo "#### \`$service\`"
    echo
    echo "- Image: \`$ref\`"
    echo "- Tag: \`${tag##*:}\`"
    echo "- Config digest (scanned = pushed): \`$scanned\`"
    echo "- Verify:"
    echo
    echo '  ```bash'
    echo "  cosign verify --certificate-identity '$identity' \\"
    echo "    --certificate-oidc-issuer '$issuer' \\"
    echo "    $ref"
    echo '  ```'
    echo
  } >> "$summary"
done
