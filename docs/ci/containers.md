# Container jobs (`changes`, `trivy-db`, `images`, `config-scan`)

Task 2.6. Builds the service images on a pull request or push, scans them with Trivy and writes an SBOM for each.
The images are built from the jars that `build-test` built and tested (see "Images are built from the tested
jars"); no image job runs Maven. Nothing is pushed to a registry (publishing is Task 2.7). No job here uses a repository secret, so all of them also
run for pull requests from forks, except the SARIF upload (a fork's token is read-only).

## Jobs

| Job | What it does |
|---|---|
| `changes` | `scripts/ci-changes.sh` runs `git diff base...head` and prints the services to build as a JSON array. A change in `common/`, the parent `pom.xml`, `.mvn/`, `.dockerignore`, `.trivyignore`, `ci.yml` or the build and scan scripts means **all six**. A change under `services/<name>/` (including its `Dockerfile` and `pom.xml`) means that service. Anything else (docs, tests) builds none. If the base is unknown (new branch, zeros, shallow history) all six are built. |
| `trivy-db` | Downloads the Trivy vulnerability DB and the Java DB once per day and caches them (`trivy-db-<trivy version>-<date>`), so the matrix jobs restore them (`fail-on-cache-miss`) and run with `--skip-db-update`. |
| `images` | Needs `build-test`. Matrix over the changed services: downloads the `service-jars` artifact, checks its checksums and restores the jar of the service. Then Buildx (BuildKit image pinned by digest) with the GitHub Actions layer cache (`scope=image-<service>`, `mode=min`), tag `ghcr.io/<owner lower-cased>/apexbank-<service>:<git-sha>`, `load: true`, `push: false`, no attestations. The image is saved as a tarball (the Docker socket is never mounted into a scanner), then: CycloneDX SBOM (artifact `sbom-<service>`, 14 days), then the scan: `--severity CRITICAL,HIGH --ignore-unfixed --exit-code 1`. SARIF goes to code scanning with category `trivy-<service>`. `security-events: write` is on this job only. |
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

## Maven Central rate limiting (HTTP 429)

Run 49761821494 failed three jobs with `429 Too Many Requests` from Maven Central: `dependency-check` (the plugin
POM, after 31 s) and the `loan-service` and `customer-service` image builds (five import BOMs, in the Dockerfile's
POM-only step). The image jobs ended after about 20 minutes, not at the 30-minute job limit: the Dockerfile's loop
ran Maven three times, each attempt about 6.3 minutes. About nine jobs were downloading at once from GitHub's shared
runner addresses.

- **Resolver settings, in one place:** `.mvn/maven.config`, read by every Maven call (local, `build-test` and
  `dependency-check`; the Docker builds no longer run Maven). Maven 3.9.16 bundles Maven Resolver 1.9.27; the keys below were read
  from that version's own classes (`ConfigurationProperties`), not from the documentation, because the current
  documentation page lists the Resolver 2.x names `aether.transport.http.*`, which Maven 3.9 ignores.

  | Key (Resolver 1.9.27) | Default | Set |
  |---|---|---|
  | `aether.connector.http.retryHandler.serviceUnavailable` (HTTP codes treated as "try again later") | `429,503` | `429,503` |
  | `aether.connector.http.retryHandler.count` | 3 | 6 |
  | `aether.connector.http.retryHandler.interval` (ms, delay = retry number x interval) | 5000 | 10000 |
  | `aether.connector.http.retryHandler.intervalMax` (ms, caps the delay and any `Retry-After`) | 300000 | 60000 |
  | `aether.connector.connectTimeout` / `aether.connector.requestTimeout` (ms) | 10000 / 1800000 | 20000 / 60000 |

  Reference: <https://maven.apache.org/resolver/configuration.html> (names differ in 2.x, see above). Checked with a
  local server that always answers 429: 4 requests for one file without the file, 7 with it.
- `-C` (strict checksums) stays on every CI Maven command. Maven Central is still the only repository.
- **Cache:** `dependency-check` has its own Maven repository cache, `m2-dependency-check-<os>-<hash of all POMs>`,
  saved only after a successful scan, so a half-filled cache is never kept. (It cannot share `build-test`'s cache:
  the two run at the same time and need different plugins.)
- **Images no longer touch Maven Central at all** (next section), so the earlier `max-parallel: 2` on the
  `images` matrix was removed. Only `build-test` and `dependency-check` still download from Central, with the
  retry settings and cache above.

## Images are built from the tested jars

Decision (2026-12-16, AGENTS.md Section 9.1 changed with the human's approval): build once, ship the tested
artifact.

1. `build-test` runs `./mvnw -B -C verify`, then `scripts/ci-jars.sh collect` copies
   `services/<service>/target/<service>-*.jar` of every service into one directory with a `SHA256SUMS` file, and
   uploads it as the artifact `service-jars` (1 day). `collect` also checks that each jar is a Spring Boot
   executable jar and that exactly one exists per service.
2. `images` and `e2e` need `build-test`. They download the artifact (`actions/download-artifact`, SHA-pinned) and run
   `scripts/ci-jars.sh restore`, which checks `SHA256SUMS`, deletes any older jar of the service, copies the jar to
   `services/<service>/target/` and checks the sum again.
3. The Dockerfile has no Maven stage. Stage 1 is the same digest-pinned Temurin JRE as the runtime; it copies the jar
   and runs `java -Djarmode=tools -jar app.jar extract --layers`. Stage 2 is the runtime as before (glibc upgrade,
   user `app` 10001, one layer per group, `JAVA_TOOL_OPTIONS`).
4. `.dockerignore` lets only `services/*/target/*-*.jar` in from `target/` (the `.jar.original` files, classes and
   reports stay out). A directory excluded and then partly re-included works with BuildKit; the context was listed
   to check that exactly the six jars arrive.

Locally: `scripts/build-images.sh [service...]` runs `./mvnw -B -q -C package -DskipTests` for the services and then
`docker compose build`; `golden-path.sh` and the demo scripts call it. It stops with a message when a service has
no jar or more than one (a stale jar of an older version).

Measured on a developer machine with a slow, lossy connection to Maven Central and the Ubuntu archive (2026-12-16):

| | Old (Maven in the Dockerfile) | New (jar from `package`) |
|---|---|---|
| Maven, `clean package -DskipTests`, all modules, `~/.m2` warm | inside every image build | 9 s, once |
| Image build, all six, layers for the glibc upgrade cached | not measured (see below) | 9 s in total (1 to 2 s each) |
| Image build with no cache at all | 2 of 6 finished: identity 561 s, customer 479 s. 4 of 6 failed after 220 to 854 s | about 288 s each, nearly all of it the `apt-get` glibc step (the same step as before) |
| One image, only the Maven stage invalidated | api-gateway still running after 16 minutes, stopped; a logged re-run of notification-service failed with `Could not transfer ... org.eclipse.sisu.inject ... from central: Read timed out` | 1 to 2 s |

The no-cache rows include the `apt-get` step, which is in both versions, so the saving per image is the Maven part:
about 270 s for identity-service (561 s against 288 s). The failures of the other old builds were not logged, so their
cause is not proven; the one logged re-run failed on Maven Central. The `apt-get` step can fail too: one build
here failed with `Err ... SHA256` hash mismatches on the Ubuntu package indexes (a corrupting connection, not a
Dockerfile error). Expect CI numbers to differ, and update this table after the first runs on GitHub.

Proof that an image contains the tested jar, checked for all six services after `scripts/build-images.sh`:
the SHA-256 of `app.jar` inside the `layers` build stage equals that of `services/<s>/target/<s>-*.jar`; every
`lib/*.jar` in the image equals the matching `BOOT-INF/lib/*.jar` nested in the Maven jar (96 to 127 files per
service); every file of the image's `app.jar` equals the matching `BOOT-INF/classes` file of the Maven jar (17 to 50
files; none missing, different or extra).

What this buys and what it costs:

- Buys: the image contains the file the tests ran against (the checksum is compared across jobs); image jobs need
  no Maven Central, no Maven cache mount and no retry loop; a base image or Dockerfile change rebuilds an image
  in seconds without recompiling.
- Costs: `images` and `e2e` now wait for the whole `build-test` job (about 4 to 5 minutes, including the Sonar
  analysis, whose failure also skips them). A Dockerfile alone is no longer enough to build an image: the jar must
  exist first. The image is only as reproducible as the jar (Maven output carries build timestamps unless
  `project.build.outputTimestamp` is set; not set here).

## Known limits

- The BuildKit image and the runner's Docker are first-party but not signature-verified here; the BuildKit image
  is pinned by digest.
- The `apt-get --only-upgrade` step makes the image depend on the Ubuntu archive at build time, and the base image
  comes from Docker Hub (unauthenticated pulls from shared runner addresses can be rate limited too).
- `build-test` is a single point: when it fails, no image is built or scanned for that run.
