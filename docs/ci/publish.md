# Publishing and verifying the images

Every service image is published to GitHub Container Registry (GHCR) by the `publish` job in
`.github/workflows/ci.yml`, signed with cosign (keyless) and shipped with its SBOM as a signed attestation.

```
ghcr.io/<owner, lower case>/apexbank-<service>:<full git commit sha>
```

There is no `latest` tag. Use the digest (`@sha256:...`) when you deploy or verify: a tag can be moved, a digest cannot.

## When it runs

- On a **push to `main`**, after `build-test` (with SonarQube), `secret-scan`, `dependency-check`, `e2e`,
  `config-scan` and `images` all succeeded. A failed or cancelled gate skips `publish`.
- Only the services that changed are built, scanned and published (`scripts/ci-changes.sh`). When no service changed
  (docs only), the `images` job is skipped, so there is nothing to publish and `publish` is skipped. That is not a
  failure. A service that did not change keeps the image of its last publish.
- **Manually, once, for the first publish of every service:** Actions → CI → Run workflow → branch `main` → tick
  *Publish all services*. The run builds, scans and publishes all six. Without the tick a manual run publishes nothing.
  The job refuses any ref other than `refs/heads/main`.

## The image that is pushed is the image that was scanned

The `images` job builds the image once, saves it with `docker save`, and Trivy scans that tarball. After a passed scan
the same tarball is uploaded as the artifact `image-<service>` (one day) together with `config-digest.txt`, the
SHA-256 of the image's config (`scripts/ci-image-digest.py`; the config holds the labels and the layer digests).
`publish` downloads the tarball, checks that its config digest is the recorded one, `docker load`s it and pushes it.
Nothing is rebuilt. After the push, `scripts/ci-publish.sh` reads the config digest back from the registry and fails
the job unless it equals the scanned one. The proof is in the job log:

```
Scanned config digest: sha256:<a>
Pushed config digest:  sha256:<a>
OK: ghcr.io/<owner>/apexbank-<service>@sha256:<manifest digest> is the scanned image.
```

The labels `org.opencontainers.image.source`, `.revision` and `.created` are set at build time, so they are part of the
scanned and published image. The `source` label also links the package to this repository.

## Verify a published image

You need [cosign](https://docs.sigstore.dev/cosign/system_config/installation/) 3.x (the job uses the version pinned by
`sigstore/cosign-installer`) and, for private packages, `docker login ghcr.io`. Take the digest from the job summary of
the publish run, or resolve a tag: `docker buildx imagetools inspect ghcr.io/<owner>/apexbank-<service>:<sha>`.

The certificate identity is this workflow file on the `main` branch; the issuer is GitHub's OIDC provider. For this
repository:

```bash
IMAGE=ghcr.io/akthar-farvees/apexbank-payment-service@sha256:<digest>
IDENTITY='https://github.com/Akthar-Farvees/apexbank-platform/.github/workflows/ci.yml@refs/heads/main'
ISSUER='https://token.actions.githubusercontent.com'

# 1. The signature
cosign verify \
  --certificate-identity "$IDENTITY" \
  --certificate-oidc-issuer "$ISSUER" \
  "$IMAGE"

# 2. The SBOM attestation (CycloneDX); the payload is the SBOM, in the predicate field
cosign verify-attestation --type cyclonedx \
  --certificate-identity "$IDENTITY" \
  --certificate-oidc-issuer "$ISSUER" \
  "$IMAGE" \
  | jq -r '.payload | @base64d | fromjson | .predicate' > sbom.cdx.json
```

For a fork, replace `Akthar-Farvees/apexbank-platform` with the fork's `owner/repo` (exact case, as in the workflow
reference). Both commands must exit 0. A signature from any other workflow, repository or branch does not match the
identity and is rejected. `publish` runs both commands itself right after signing, so a publish whose signature does
not verify fails.

Check the labels: `docker buildx imagetools inspect --format '{{json .Image}}' "$IMAGE" | jq '.config.Labels'`.

## One-time setup (human)

- Settings → Actions → General → Workflow permissions: leave read-only. `publish` asks for `packages: write` and
  `id-token: write` itself, on that job only.
- The first push creates each package as private and links it to the repository through the `source` label, so the
  workflow may update it afterwards. If a package of that name already exists and is not linked, open it under
  Packages → Package settings → Manage Actions access and add this repository with the Write role.
- To let anyone verify an image without logging in, set each package's visibility to Public (Package settings →
  Danger zone). That is a one-way choice for a public repository's packages; decide it deliberately.

## What is not covered

- Signing proves where an image was built (this workflow, on `main`) and ties it to its SBOM. It does not make the
  contents safe: that is the job of the Trivy scan before publishing.
- Nothing is deployed in Phase 2. Phase 3 should deploy by digest and verify the signature before ECS pulls it.
