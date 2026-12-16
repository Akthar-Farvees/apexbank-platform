# Container jobs (`changes`, `trivy-db`, `images`, `config-scan`)

Task 2.6. Builds the service images on a pull request or push, scans them with Trivy and writes an SBOM for each.
Nothing is pushed to a registry (publishing is Task 2.7). No job here uses a repository secret, so all of them also
run for pull requests from forks, except the SARIF upload (a fork's token is read-only).

## Jobs

| Job | What it does |
|---|---|
| `changes` | `scripts/ci-changes.sh` runs `git diff base...head` and prints the services to build as a JSON array. A change in `common/`, the parent `pom.xml`, `.mvn/`, `.dockerignore`, `.trivyignore`, `ci.yml` or the build and scan scripts means **all six**. A change under `services/<name>/` (including its `Dockerfile` and `pom.xml`) means that service. Anything else (docs, tests) builds none. If the base is unknown (new branch, zeros, shallow history) all six are built. |
| `trivy-db` | Downloads the Trivy vulnerability DB and the Java DB once per day and caches them (`trivy-db-<trivy version>-<date>`), so the matrix jobs restore them (`fail-on-cache-miss`) and run with `--skip-db-update`. |
| `images` | Matrix over the changed services. Buildx (BuildKit image pinned by digest) with the GitHub Actions layer cache (`scope=image-<service>`), tag `ghcr.io/<owner lower-cased>/apexbank-<service>:<git-sha>`, `load: true`, `push: false`, no attestations. The image is saved as a tarball (the Docker socket is never mounted into a scanner), then: CycloneDX SBOM (artifact `sbom-<service>`, 14 days), then the scan: `--severity CRITICAL,HIGH --ignore-unfixed --exit-code 1`. SARIF goes to code scanning with category `trivy-<service>`. `security-events: write` is on this job only. |
| `config-scan` | `scripts/ci-config-scan.sh`: Trivy `config` on all Dockerfiles (HIGH and CRITICAL fail), and `scripts/ci-check-compose.py` on `deploy/local/docker-compose.yml`. Always runs; it needs no build. |

**Trivy has no Compose scanner.** `trivy config` reads Dockerfiles, Kubernetes, Terraform, CloudFormation, Helm,
Azure ARM and Ansible, and silently skips `docker-compose.yml` (checked with 0.77.0: 6 files detected, all
Dockerfiles). `ci-check-compose.py` therefore covers the Compose file with a few HIGH/CRITICAL rules of its own:
privileged, added capabilities, host namespaces, the Docker socket, unconfined security profiles, a missing or
`latest` image tag, published ports not bound to loopback, and literal secrets. It is not Trivy; it only checks what
it lists.

The config scan uses the checks built into the pinned Trivy (`--skip-check-update`), so the result changes only
when Trivy is updated. Trivy logs an `ERROR ... Falling back to embedded checks` line; that is expected.

## Trivy: pinned and verified

Trivy runs from `ghcr.io/aquasecurity/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36`
(`TRIVY_IMAGE` in `ci.yml`), through `scripts/ci-trivy.sh`, which refuses any other form of image name and runs it
with the runner's user, no capabilities and `no-new-privileges`. `aquasecurity/trivy-action` and `setup-trivy` are
not used (GHSA-69fq-xp46-6x23, March 2026). v0.77.0 was published on 2026-12-01, after the exposure window
(2026-03-19 to 2026-03-23).

Verify before changing the pin (cosign v3.1.6 was used from `ghcr.io/sigstore/cosign/cosign:v3.1.6`):

```bash
cosign verify \
  --certificate-identity-regexp 'https://github\.com/aquasecurity/' \
  --certificate-oidc-issuer 'https://token.actions.githubusercontent.com' \
  --new-bundle-format \
  ghcr.io/aquasecurity/trivy@sha256:<digest>
```

To update: pick a release outside the window, resolve its digest (`docker buildx imagetools inspect`), run the
command above, and change `TRIVY_IMAGE`. The vulnerability DB and Java DB are downloaded from `ghcr.io` or
`mirror.gcr.io` by Trivy itself; their signatures are not verified here.

## `.trivyignore`

Empty at the start. Fix a finding rather than ignoring it. An entry is `<id> exp:yyyy-mm-dd` with a justification in
the comment lines directly above it, and an expiry at most 90 days away. `scripts/ci-check-suppressions.py
.trivyignore` (run in `images` and `config-scan`) fails on a missing justification, a malformed or past date, or a
date more than 90 days out. Trivy itself stops ignoring an id after its date.

## Base image finding (fixed in this task)

The six images ran `eclipse-temurin:21.0.13.1_2-jre-noble`, the newest `21` JRE-noble tag (2026-12-04), with glibc
`2.39-0ubuntu8.12`: HIGH CVE (`libc6`, `libc-bin`, `locales`), fixed in `2.39-0ubuntu8.13`. No newer tag existed, so
the runtime stage pins the tag with its digest and runs `apt-get install --only-upgrade libc6 libc-bin locales`
(lists deleted afterwards). Remove that line once a newer Temurin tag ships `8.13` or later.

## Known limits

- The Buildx layer cache does not hold the Maven cache mount, so a layer whose inputs changed downloads its
  dependencies again.
- The BuildKit image and the runner's Docker are first-party but not signature-verified here; the BuildKit image
  is pinned by digest.
- The `apt-get --only-upgrade` step makes the image depend on the Ubuntu archive at build time.
