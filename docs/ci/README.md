# The CI/CD pipeline

The single entry point. The workflow files are [`ci.yml`](../../.github/workflows/ci.yml) and
[`codeql.yml`](../../.github/workflows/codeql.yml); the Dependabot setup is
[`dependabot.yml`](../../.github/dependabot.yml). Details of each part are in the pages linked below, not repeated here.

## Jobs and how they depend on each other

```mermaid
flowchart LR
  subgraph PR["Every pull request and push to main"]
    SS[secret-scan]
    WL[workflow-lint]
    BT[build-test<br/>Maven + Sonar]
    DC[dependency-check]
    CS[config-scan]
    CH[changes]
    E2E[e2e<br/>Compose + Newman]
    TDB[trivy-db]
    IMG["images matrix<br/>build, SBOM, Trivy"]
  end
  subgraph MAIN["Main only"]
    PUB["publish<br/>push, cosign sign, attest"]
  end
  subgraph CQ["codeql.yml: PR, main, weekly"]
    CODEQL["analyze<br/>java-kotlin, actions"]
  end
  BT --> E2E
  CH --> TDB
  CH --> IMG
  TDB --> IMG
  BT --> IMG
  SS --> PUB
  BT --> PUB
  DC --> PUB
  E2E --> PUB
  CS --> PUB
  IMG --> PUB
  CH --> PUB
```

`secret-scan` and `dependency-check` also run weekly (new leaks and new CVEs appear for unchanged code). `workflow-lint`,
`secret-scan`, `build-test`, `dependency-check`, `config-scan` and `changes` have no `needs`. `publish` runs only on a push
to `main` (or the manual first publish) and only when every gate passed. Nothing in the pipeline uses
`pull_request_target`.

## What each job uses, what fails it, what it leaves behind

| Job | Tool and pinned version | Fails the build when | Evidence |
|---|---|---|---|
| `secret-scan` | Gitleaks v8.30.1, image by digest (`scripts/ci-gitleaks.sh`) | any secret in the scanned commits, or an incomplete scan | SARIF in the Security tab (`gitleaks`) |
| `workflow-lint` | actionlint 1.7.12 (release binary, SHA-256 in `scripts/ci-actionlint.sh`); the runner's shellcheck (version printed in the log) | any finding in `.github/workflows/*.yml` or `scripts/**/*.sh` | job log |
| `build-test` | JDK Temurin 21.0.13.1+2, Maven 3.9.16 via the wrapper, JaCoCo, `sonar-maven-plugin` 5.9.0.7382 | a test, JaCoCo below 70% per module, or the Sonar quality gate | job summary, `test-reports`, `coverage-reports`, `service-jars` artifacts; [SonarQube](sonarqube.md) |
| `dependency-check` | OWASP dependency-check-maven 13.1.0 | a vulnerable dependency with CVSS 7 or higher, a bad suppression file | SARIF (`dependency-check`), HTML report |
| `e2e` | Docker Compose, Newman 6.2.3 (lock file) | any golden-path assertion, or an unbalanced ledger | job summary, `e2e-newman` artifact; [e2e](e2e.md) |
| `changes` | plain git (`scripts/ci-changes.sh`) | never (it only selects services) | job log |
| `trivy-db` | Trivy 0.77.0, image by digest | the database cannot be downloaded | cache |
| `images` (per service) | Docker Buildx (docker driver), Trivy 0.77.0 | a fixable CRITICAL or HIGH vulnerability or secret in the image, or an invalid ignore file | SARIF (`trivy-<service>`), `sbom-<service>` (CycloneDX), job summary; [containers](containers.md) |
| `config-scan` | Trivy `config` 0.77.0, `ci-check-compose.py`, `ci-check-base-images.py` | a HIGH or CRITICAL misconfiguration, a base image that does not come from the pin file or is missing on ECR Public | job log |
| `publish` | cosign (version pinned by `cosign-installer`) | a push, signature or attestation failure; the image differs from the scanned one | signed images on GHCR, SBOM attestations; [publish](publish.md) |
| CodeQL (`codeql.yml`) | `github/codeql-action` v4.39.6, queries of that release | findings are alerts in the Security tab; the job fails only if the analysis itself fails | SARIF (`/language:java-kotlin`, `/language:actions`) |

**CodeQL for Java runs with `build-mode: none`.** It reads the source without building. A build would run Maven against
Maven Central, which answers `429` when many runners share addresses. The trade-off: without a build CodeQL resolves
types and generated code less completely, so it can miss flows that pass through them. Dependency-Check, Sonar and the
tests cover part of that. The `actions` analysis lints our workflows for script injection and permission problems.

## Pinning policy

Every GitHub Action is pinned to a full 40-character commit SHA with `# vX.Y.Z`; every container image to a digest; nothing
is installed with `curl | bash`; every download is verified by checksum or signature. Reason: in March 2026 the version
tags of `aquasecurity/trivy-action` and `setup-trivy` were force-pushed to credential-stealing malware, and a tag is only
a pointer. A SHA names content.

**Dependabot updates by itself** (weekly, Monday 06:00 Asia/Colombo; minor and patch grouped per ecosystem, majors one
pull request each): Maven dependencies and plugins, GitHub Actions (SHA and comment together), Newman in `tests/e2e`,
and the base images in `deploy/base-images/Dockerfile`. Held back on purpose, with the reason in `dependabot.yml`:
Spring Boot minor and major (stay on 4.1.x until Spring Cloud AWS supports 4.2), Spring Cloud and Spring Cloud AWS
majors, Java and PostgreSQL majors.

**Pinned by hand, needs a manual review and bump:**

| What | Where | How to bump |
|---|---|---|
| Gitleaks image | `GITLEAKS_IMAGE` in the `secret-scan` job | Pick a release, resolve the digest of `ghcr.io/gitleaks/gitleaks:<tag>` (`docker buildx imagetools inspect`), change tag and digest together, check the job on the pull request. |
| Trivy image | `TRIVY_IMAGE` in `ci.yml` | Pick a release published outside the March 2026 window, verify its signature with cosign (steps in [containers](containers.md)), change tag and digest together. Expect new findings: read the `images` and `config-scan` logs. |
| cosign | `sigstore/cosign-installer` (Dependabot) and the cosign version it installs | Bump the installer action; read its release notes for the cosign version it brings. Verify an image after the first publish ([publish](publish.md)). |
| actionlint | `version` and the two SHA-256 values in `scripts/ci-actionlint.sh` | Pick a release at github.com/rhysd/actionlint/releases, copy the linux_amd64 and linux_arm64 lines of `actionlint_<version>_checksums.txt` into the script, run it locally. |
| Maven wrapper and Maven | `.mvn/wrapper/maven-wrapper.properties` (checksums included) | `./mvnw wrapper:wrapper -Dmaven=<version>` and keep the distribution checksum; run `./mvnw -C verify`. |
| JDK | `java-version` in `ci.yml` and the base image | Keep CI's Temurin build equal to the base image's; bump the pin file and the two `java-version` lines in the same change. |
| Node, npm | the runner image (no `setup-node`) | Not pinned; Newman's tree is pinned by `package-lock.json`. The `overrides` in `tests/e2e/package.json` are security pins: review them when Newman is bumped ([e2e](e2e.md)). |
| Base images | `deploy/base-images/Dockerfile` | Normally a Dependabot pull request, with no other edit ([containers](containers.md)). By hand: change the tag and digest in that one file. |
| shellcheck | the runner image | Not pinned; its version is printed in the `workflow-lint` log. |

## Suppression policy

`dependency-check-suppressions.xml` and `.trivyignore` start empty. Fix a finding instead of suppressing it. An entry needs
a written reason (why it cannot be exploited here, or why it cannot be fixed yet) and an expiry at most 90 days away;
`scripts/ci-check-suppressions.py` fails the job on a missing reason or date. Nothing is suppressed in code scanning or in
`# shellcheck disable=` without an inline reason. A CodeQL alert that is a false positive is dismissed in the Security tab
with a reason, not hidden in a file.

## Secrets

| Name | Actions secret | Dependabot secret | Used by |
|---|---|---|---|
| `SONAR_TOKEN` | yes | yes | the Sonar step of `build-test` |
| `NVD_API_KEY` | yes | yes | the data update step of `dependency-check` |

A workflow run that Dependabot starts cannot read Actions secrets, only Dependabot secrets, so both exist in both places
([GitHub docs](https://docs.github.com/en/code-security/dependabot/troubleshooting-dependabot/troubleshooting-dependabot-on-github-actions)).
`SONAR_ORGANIZATION` and `SONAR_PROJECT_KEY` are repository variables, not secrets. `GITHUB_TOKEN` is the only other
credential (publish job, GHCR and OIDC signing). Rotation: create the new token at its provider (SonarQube Cloud, NVD),
update **both** places, run the pipeline on a pull request, then revoke the old token. Rotate on suspicion of leaks at
once. No other secret exists; the e2e job generates its passwords and keys on the runner.

## Handling a Dependabot pull request

1. Wait for CI. Every check must be green; do not merge a red one, and do not edit a base image pin by hand to make it
   pass. A `config-scan` failure that says ECR Public does not serve the new digest yet is mirror lag: re-run the job later.
2. Read what changed. A patch or minor update: the grouped list is enough. A **major**: read the changelog or release
   notes, and look at what the project uses from it.
3. For a base image: Trivy decides whether the new base is acceptable. A new finding means a failed `images` job, not a bug in the bump.
4. Squash-merge, with the commit body ending in exactly the trailer line below (the repository's rule). From the repo root:

```bash
gh pr merge <n> --squash --admin --body-file - <<'EOF'
Bumps the dependencies of this pull request; CI is green.

Authored-By: Akthar-Farvees aktharfarvees.dev@gmail.com
EOF
```

## More detail

- [containers.md](containers.md): images, Trivy, the base image pin file, no Docker Hub pulls
- [e2e.md](e2e.md): the golden path in CI, Newman's pinned tree
- [publish.md](publish.md): push, cosign signature, SBOM attestation, how to verify
- [sonarqube.md](sonarqube.md): the quality gate and its settings
