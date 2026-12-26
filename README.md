# ApexBank Micro-Lending & Instant Payment Platform

Cloud Computing mini project — The Open University of Sri Lanka (OUSL), Department of Electrical and Computer Engineering.

ApexBank's legacy monolithic Java micro-lending and peer-to-peer (P2P) payment engine suffers thread exhaustion and connection-pool timeouts when traffic spikes by 3,000% (salary payouts, festivals). This repository refactors it into containerized Spring Boot microservices, deployed on AWS (Amazon ECS on AWS Fargate) in later phases.

Targets: zero data loss (RPO = 0 within a region), 99.99% availability, sub-second payment latency, encrypted secret management, and static security scanning before production.

> Agents and contributors: read [`AGENTS.md`](AGENTS.md) and [`docs/plan.md`](docs/plan.md) first.

## Architecture summary

| Service | Port | Database | Owns |
|---|---|---|---|
| api-gateway | 8080 | — | Routing, JWT check, rate limits, correlation IDs |
| identity-service | 8081 | `identity_db` | Users, credentials, roles, JWT issuing, JWKS |
| customer-service | 8082 | `customer_db` | Customer profile, KYC status |
| loan-service | 8083 | `loan_db` | Loan applications, scoring, decisions |
| payment-service | 8084 | `payment_db` | Wallets, double-entry ledger, transfers, disbursements, idempotency |
| notification-service | 8085 | `notification_db` | Notifications, append-only audit trail |

Each service owns its database; data from other services is obtained only through their APIs. Locally, only the gateway (8080) and PostgreSQL (5432, for debugging) are published, both on `127.0.0.1`.

## Prerequisites

- JDK 21
- Git
- Docker, running, with Docker Compose v2 (for `up --wait`)
- Node.js 16 or later with npm (`scripts/golden-path.sh` installs Newman from the lockfile `tests/e2e/package-lock.json` with `npm ci --ignore-scripts`, on first use)
- `curl` and `openssl`
- Ports 8080 and 5432 free on `127.0.0.1`
- Internet access for the first build: Maven's dependencies, the base images and Newman are downloaded. The Dockerfiles do not run Maven: [`scripts/build-images.sh`](scripts/build-images.sh) packages the jars with `./mvnw`, then builds the images from them.

## Run it locally

Clone the repository, then run from its root, in this order:

```bash
git clone git@github.com:Akthar-Farvees/apexbank-platform.git && cd apexbank-platform
./scripts/gen-jwt-keys.sh        # once: creates deploy/local/secrets/*.pem
./scripts/init-local-env.sh      # once: creates deploy/local/.env with random secrets
./mvnw -B verify                 # build and all tests (needs Docker, for Testcontainers)
./scripts/build-images.sh        # the jars (Maven), then the six Docker images built from them
scripts/compose.sh up -d --wait
./scripts/golden-path.sh         # end-to-end test through the gateway, then the ledger check
```

`./scripts/check-ledger.sh` checks on its own that every ledger transaction balances. To stop:

```bash
scripts/compose.sh down   # add -v to delete the data
```

## API reference

The contracts in [`contracts/openapi/`](contracts/openapi/) are the API documentation. `./scripts/docs-preview.sh` renders them with the Redocly CLI (needs Docker) into the git-ignored `docs-preview/` folder, one page per service; open the pages in a browser with internet access, which they need to load the Redoc viewer. No Swagger UI is served. In the `local` profile each business service returns its own description as JSON at `/v3/api-docs`, reachable inside the Compose network only.

## Golden path

[`tests/e2e/golden-path.postman_collection.json`](tests/e2e/golden-path.postman_collection.json) walks through AGENTS.md Section 10: two new customers register, pass KYC, one borrows and pays the other, and replays, refusals, access control and notifications are checked. Every run creates new customers, so it can be repeated on the same database.

`scripts/golden-path.sh` starts the stack if it is not up and healthy, and leaves it running. A stack that is already up is used as it is, so after a code change run `./scripts/build-images.sh` and then the `up -d --wait` command again.

Reports are written to the git-ignored `newman/` directory:

```bash
less newman/golden-path.txt      # each request and assertion, and the totals
less newman/golden-path.xml      # JUnit XML, for an IDE or a CI server
```

Login and registration allow 5 requests a minute from one address. A third run within a minute is refused with `429`; the script then waits as long as `Retry-After` says and runs once more.

In the Postman app: import the collection and [`tests/e2e/local.postman_environment.json`](tests/e2e/local.postman_environment.json), then run the whole collection with the Collection Runner. Step 16 reads the database, so also run `./scripts/check-ledger.sh`.

The API gateway on `127.0.0.1:8080` is the only application service reachable from the host; the others publish no ports. To call one directly, use a throwaway container on the Compose network, for example `docker run --rm --network apexbank_default curlimages/curl:8.24.0 http://identity-service:8081/.well-known/jwks.json`.

If your `.env` was created before `LOCAL_UID` and `LOCAL_GID` existed, append them: `printf 'LOCAL_UID=%s\nLOCAL_GID=%s\n' "$(id -u)" "$(id -g)" >> deploy/local/.env`.

Per-service demos, which start and stop the stack themselves: `./scripts/demo/customer-demo.sh`, `./scripts/demo/notification-demo.sh`, `./scripts/demo/payment-demo.sh` and `./scripts/demo/loan-demo.sh`.

Database users and passwords are created only when the Postgres volume is first initialised. After `init-local-env.sh --force`, remove the volume with `down -v`. Compose needs `--env-file` on every command, including `down`.

## Shared `common` module

A servlet service that depends on `common` gets, through auto-configuration: Problem Details errors, `400` for unknown properties in request JSON, `X-Correlation-Id` handling, JWT issuer/audience/expiry checks, rejection of service tokens on `/api/v1/**`, and a deny-by-default filter chain. A service that declares its own `SecurityFilterChain` must call `ResourceServerSecurity.apply(http)` on it. The gateway does not use `common`.

| Property | Default | Notes |
|---|---|---|
| `apexbank.security.jwt.issuer` | `apexbank-identity` | |
| `apexbank.security.jwt.audience` | `apexbank-api` | |
| `apexbank.service-token.client-id` | none | Setting it enables the service-token client |
| `apexbank.service-token.client-secret` | none | Secret; supply from the environment |
| `apexbank.service-token.identity-base-url` | `http://localhost:8081` | |
| `apexbank.service-token.refresh-margin` | `30s` | Refresh this long before expiry |

## Metrics (`metrics` module)

In the `aws` profile only, all six services send a few metrics to CloudWatch every minute, namespace `ApexBank`, dimension `application` (the service name). Every custom metric costs money, so the list is closed: `jvm.memory.used.value` (heap), `jvm.gc.pause.count`/`.sum`/`.max`, `jvm.threads.live.value`, `process.cpu.usage.value`, and `http.server.requests.count` and `.percentile.value` (p95), these two also with the dimension `outcome`. Actuator requests are not counted. Elsewhere nothing is published. Load test: [`tests/load/`](tests/load/README.md).

## Continuous integration

[`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs on every pull request and every push to `main`. The `secret-scan` job runs Gitleaks (image pinned by digest) over a pull request's commits, or over the full history on `main` and once a week, and uploads the findings to code scanning. The `build-test` job runs `./mvnw -B -C verify`, uploads the six tested service jars as the artifact `service-jars` (1 day; the images and `e2e` jobs build from exactly these files and run no Maven), sends the code and coverage to SonarQube Cloud and fails if the [quality gate](docs/ci/sonarqube.md) fails or `SONAR_TOKEN` is missing (only pull requests from forks skip the analysis), writes test counts and line coverage to the run's summary page, and keeps the Surefire, Failsafe and JaCoCo reports as artifacts for 14 days.

The `dependency-check` job runs OWASP Dependency-Check over the runtime and compile dependencies of all modules, on the same events and weekly, and fails on any vulnerability with a CVSS score of 7 or higher. It uploads an HTML report as an artifact and the findings to code scanning. It needs the `NVD_API_KEY` secret and fails without it (only pull requests from forks skip it). Fix a finding by upgrading the dependency. Suppress only a proven false positive, in [`dependency-check-suppressions.xml`](dependency-check-suppressions.xml), with `<notes>` giving the reason and an `until` date.

The `e2e` job (after `build-test`) builds the six images from the tested jars, starts the Compose stack with passwords and a JWT key pair generated fresh on the runner (it uses no repository secret), runs `./scripts/golden-path.sh` and always runs `down -v` at the end. The run's summary page shows Newman's requests and assertions, any failed assertion, and the ledger result. The Newman reports (JUnit XML and CLI text) are kept as the `e2e-newman` artifact for 14 days. After a failure only, the Compose logs are kept as `e2e-compose-logs` for 7 days; [`scripts/ci-check-no-secrets.sh`](scripts/ci-check-no-secrets.sh) first checks both for this run's secret values, JWTs and private keys, and a match stops the upload. Details and the timeout: [docs/ci/e2e.md](docs/ci/e2e.md).

The `changes` job decides with `git diff` which services changed (a change in `common/`, `metrics/`, the parent POM, `.mvn/` or the build and scan setup means all six). For each of them the `images` job (after `build-test`) builds the image from the tested jar with Docker Buildx (`docker` driver, base image from AWS ECR Public rather than Docker Hub: see `docs/ci/containers.md`; tag `ghcr.io/<owner>/apexbank-<service>:<git-sha>`, never `latest`, not pushed), writes a CycloneDX SBOM (artifact `sbom-<service>`, 14 days) and scans the image with Trivy, failing on fixable HIGH or CRITICAL findings; the findings go to code scanning under the category `trivy-<service>`. The `config-scan` job checks the Dockerfiles with Trivy and the Compose file with a small script, and fails on HIGH or CRITICAL misconfigurations. Trivy runs from its image pinned by digest and verified with cosign, never from `trivy-action`. [`.trivyignore`](.trivyignore) is empty; each entry needs a justification and an expiry date. Details: [docs/ci/containers.md](docs/ci/containers.md).

Limits of the secret scan:

- Gitleaks does not look at the changes made inside a merge commit. Only squash merges are allowed, so `main` gets no new merge commits. A merge commit inside a pull request branch is not scanned on the pull request: its changes are scanned only after the squash, on `main`.
- A pull request can silence a finding, so review any change to `.gitleaks.toml` and any new `gitleaks:allow` comment (`CODEOWNERS` comes in Task 2.8).

Every action is pinned to a full commit SHA, with the version in a comment. To change the Maven version, update `distributionSha256Sum` in `.mvn/wrapper/maven-wrapper.properties` as well as the URL. If the wrapper download from `repo.maven.apache.org` fails, CI tries `repo1.maven.org` and then Google's mirror of Maven Central (`maven-central.storage-download.googleapis.com`); the same checksum applies to all three.

## Security

No secrets are committed. Local secrets live only in the git-ignored `deploy/local/.env` and `deploy/local/secrets/`. Secret scanning runs via Gitleaks (`pre-commit install` to enable the hook).

## Documentation

- [`AGENTS.md`](AGENTS.md) — rules for contributors and AI agents
- [`docs/plan.md`](docs/plan.md) — phase-by-phase plan
- [`docs/architecture.md`](docs/architecture.md), [`docs/adr/`](docs/adr/README.md) and [`contracts/openapi/`](contracts/openapi/)
- [`docs/evidence/phase-1/`](docs/evidence/phase-1/README.md) — Phase 1 verification, including how to render the API reference
