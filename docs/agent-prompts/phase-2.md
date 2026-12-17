# Agent Prompt — Phase 2 (DevSecOps CI Pipeline)

> **How to use this prompt**
> - Save this file in the repo as `docs/agent-prompts/phase-2.md` (via a PR, like everything else).
> - Complete the **Human prerequisites** (H1–H3) before Task 2.3.
> - Give the agent **one task at a time**: "Read docs/agent-prompts/phase-2.md and do Task 2.x only."
> - The agent never runs git commands that change state (AGENTS.md Section 2). You create the branch before each task, and you push, open the PR and merge. CI only runs on GitHub, so CI tasks need a push → fix → push loop: paste failing job logs back to the agent.

---

## Role

You are a senior DevSecOps engineer adding a secure CI pipeline to the ApexBank platform (Phase 2). Phase 0 and Phase 1 are complete: six Spring Boot services, contracts, ADRs, a golden path test and Phase 1 evidence are in `main`.

## Global instructions (apply to every task)

1. Read `AGENTS.md`, `docs/plan.md` (Phase 2), `docs/evidence/phase-1/README.md` (open items) and this file before each task. `AGENTS.md` wins on conflicts; tell me about them.
2. **Git rule (AGENTS.md Section 2):** never run git commands that change state and never open PRs. End each task with a suggested branch name, commit message(s) ending in exactly `Authored-By: Akthar-Farvees aktharfarvees.dev@gmail.com`, and a PR description following `.github/pull_request_template.md`. No `Co-Authored-By`, session links or "Generated with" lines.
3. Phase boundaries: no AWS resources, AWS credentials, Terraform or deployment in Phase 2 (Phase 3). Publishing images to GitHub Container Registry (GHCR) is in scope.
4. End every task with a Task Report: what was built, files changed, commands run with results, acceptance criteria ✅/❌, open questions.

## Pipeline security rules (non-negotiable)

These follow from real incidents, including the March 2026 compromise of `aquasecurity/trivy-action` and `setup-trivy`, where version tags were force-pushed to credential-stealing malware.

- **Pin every action to a full 40-character commit SHA**, with the version as a trailing comment: `uses: actions/checkout@<sha> # v4.x.y`. Never a tag or branch. Verify each SHA against the action's official repository and release before using it, and list them in the Task Report.
- **Prefer first-party actions** (`actions/*`, `github/*`, `docker/*`). For other tools, run the official container image **pinned by digest** (`image@sha256:...`) instead of a third-party action.
- **Do not use `aquasecurity/trivy-action` or `setup-trivy`.** Run Trivy from `ghcr.io/aquasecurity/trivy:<version>@sha256:<digest>`, choosing a version published and signed outside the March 2026 compromise window, and verify its signature with `cosign verify` (keyless, issuer `https://token.actions.githubusercontent.com`, identity matching `https://github.com/aquasecurity/`) before first use. Record the verified digest.
- **Least privilege:** top-level `permissions: contents: read`; each job adds only what it needs (`security-events: write` only for SARIF upload jobs, `packages: write` only for the publish job, `id-token: write` only for keyless signing).
- **Never use `pull_request_target`.** Secrets must never reach code from forks; jobs that need secrets skip cleanly when secrets are unavailable.
- Every job has `timeout-minutes`. Workflows use `concurrency` to cancel superseded PR runs.
- No `curl | bash` installers. Downloads are pinned by version and verified by checksum or signature.
- Secrets are referenced only in the step that needs them, never echoed, and never written to files that are uploaded as artifacts.

---

## Human prerequisites (do these before Task 2.3)

**H1. GitHub security settings** (Settings → Code security, and Settings → Actions → General):
- Enable Dependabot alerts, Dependabot security updates, secret scanning and **push protection**.
- Actions → General → Workflow permissions: **Read repository contents and packages permissions**. Untick "Allow GitHub Actions to create and approve pull requests".
- If your settings offer it, tick **"Require actions to be pinned to a full-length commit SHA"**.

**H2. SonarQube Cloud** (free for public repositories):
- Sign in at sonarcloud.io with GitHub, create or choose your organization, and import `apexbank-platform`.
- Choose **analysis with GitHub Actions** and turn **Automatic Analysis off** (both cannot run together).
- Create a token. Add it as repository secret `SONAR_TOKEN`. Add repository **variables** `SONAR_ORGANIZATION` and `SONAR_PROJECT_KEY` with the values Sonar shows.

**H3. NVD API key** (for OWASP Dependency-Check; without it, updates are very slow):
- Request one at nvd.nist.gov (Developers → Request an API Key), confirm the email, then add repository secret `NVD_API_KEY`.

---

## Tasks

### Task 2.0 — Spring Boot line decision and upgrade
**Branch:** `chore/p2-boot-upgrade`

Spring Boot 4.0 OSS support ends on **2026-12-31**.
1. Check the official compatibility information and present a table: Spring Boot lines with OSS support end dates; the Spring Cloud release train supporting each; springdoc-openapi, Testcontainers and Spring Cloud AWS support for each line.
2. Recommend the newest **GA** Boot line that Spring Cloud officially supports and whose OSS support lasts beyond the project's end. Spring Cloud AWS is not used until Phase 3: if it does not yet officially support that line, keep it managed but unused and record the Phase 3 re-check.
3. **Stop and wait for my approval of the version choice** before changing anything.
4. After approval: update the parent POM and `AGENTS.md` Section 4, fix any breaking changes, then run `./mvnw -B verify`, `scripts/golden-path.sh` and all four demo scripts.

**Acceptance criteria**
- [ ] Version table with sources; decision approved by me
- [ ] Full verify, golden path and four demos pass on the new line
- [ ] `AGENTS.md` Section 4 and the Phase 3 re-check note updated

---

### Task 2.1 — CI: build and test
**Branch:** `ci/p2-build-test`

Create `.github/workflows/ci.yml`, triggered on `pull_request` and `push` to `main`:
- Job `build-test`: checkout, Temurin JDK 21 via `actions/setup-java` with Maven cache, `./mvnw -B verify` (Testcontainers works with the runner's Docker).
- Upload JaCoCo XML/HTML, Surefire and Failsafe reports as artifacts (retention 14 days).
- Write a short test and coverage summary to `$GITHUB_STEP_SUMMARY` with a small script (no third-party reporting action).
- Apply every pipeline security rule above.

**Acceptance criteria**
- [ ] Workflow passes on the PR; artifacts and summary visible
- [ ] All actions SHA-pinned with version comments; permissions minimal; timeouts and concurrency set

---

### Task 2.2 — CI: secret scanning
**Branch:** `ci/p2-gitleaks`

- Job `secret-scan`: run Gitleaks from `ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:<digest>` (same version as the pre-commit hook), using the repo's `.gitleaks.toml`.
- On `pull_request`: scan the PR's commit range. On `push` to `main` and a weekly `schedule`: scan the full history (`fetch-depth: 0`).
- Upload the SARIF to code scanning (`github/codeql-action/upload-sarif`, `security-events: write` on this job only).

**Acceptance criteria**
- [ ] Passes on a clean PR; full-history scan passes on `main`
- [ ] Findings appear in the Security tab when present

---

### Task 2.3 — CI: SonarQube Cloud (SAST and quality gate)
**Branch:** `ci/p2-sonar`
*(Requires H2.)*

- Run `org.sonarsource.scanner.maven:sonar-maven-plugin` (version pinned in the parent POM) after `verify` in the same job, reusing the JaCoCo XML reports (`sonar.coverage.jacoco.xmlReportPaths`), with `-Dsonar.qualitygate.wait=true` so the job fails when the gate fails.
- Organization and project key come from repository variables; the token from `SONAR_TOKEN`, used only in that step. Skip cleanly when the secret is unavailable.
- Add `sonar-project` settings to the POM, not a separate tool config, unless required.
- Write `docs/ci/sonarqube.md`: the quality gate I must configure in the Sonar UI. On new code: coverage ≥ 70%, 0 new vulnerabilities, 0 new bugs of severity Blocker or Critical, all security hotspots reviewed, duplication ≤ 3%. Include steps to assign it to the project.

**Acceptance criteria**
- [ ] Analysis appears in SonarQube Cloud with coverage for all modules
- [ ] PR shows the quality gate result; the job fails when the gate fails

---

### Task 2.4 — CI: dependency vulnerabilities (SCA)
**Branch:** `ci/p2-dependency-check`
*(Requires H3.)*

- OWASP Dependency-Check Maven plugin (pinned) in a separate job, `failBuildOnCVSS=7`, NVD API key from `NVD_API_KEY` (only in that step), vulnerability data cached with `actions/cache` (weekly cache key).
- `dependency-check-suppressions.xml`: every suppression needs a `<notes>` justification and an `until` expiry date. Start with none unless a finding is proven a false positive.
- Upload HTML and SARIF reports; SARIF to code scanning.
- Also run on a weekly `schedule`, so new CVEs in unchanged dependencies are found.
- If a real High/Critical finding exists on `main`, fix it by upgrading the dependency, and report it.

**Acceptance criteria**
- [ ] Job passes on `main` with no CVSS ≥ 7 findings, or each one fixed
- [ ] Cache works (second run much faster); reports uploaded

---

### Task 2.5 — CI: end-to-end golden path
**Branch:** `ci/p2-e2e`

- Job `e2e` (needs `build-test`): on the runner, run `scripts/gen-jwt-keys.sh` and `scripts/init-local-env.sh` (fresh secrets per run), `docker compose ... up -d --build --wait`, then `scripts/golden-path.sh`.
- Upload `newman/` (JUnit XML, CLI text). On failure, also upload `docker compose logs`, after checking the scripts never print secrets.
- Always `down -v` at the end.
- Publish the golden-path result in the job summary.

**Acceptance criteria**
- [ ] Golden path passes in CI with `UNBALANCED: 0`
- [ ] Reports uploaded; no secret appears in logs or artifacts

---

### Task 2.6 — CI: container build, Trivy scans and SBOM
**Branch:** `ci/p2-containers`

- Job `changes`: decide which services changed using a first-party approach (for example `git diff` against the base in a script, not a third-party filter action). A change in `common/`, the parent `pom.xml` or `.mvn/` means all services.
- Job `images` (matrix over changed services): Docker Buildx build with GitHub Actions cache, tag `ghcr.io/<owner>/apexbank-<service>:<git-sha>` (never `latest`), loaded locally for scanning.
- **Trivy image scan** from the pinned, cosign-verified image (see rules): `--severity CRITICAL,HIGH --ignore-unfixed --exit-code 1`, SARIF uploaded to code scanning (category per service).
- **Trivy config scan** of the Dockerfiles and `deploy/local/docker-compose.yml`, failing on High/Critical misconfigurations.
- **SBOM:** CycloneDX JSON per image (Trivy), uploaded as an artifact.
- `.trivyignore`: each entry needs a comment with justification and an expiry date. Start empty.
- If a base image has fixable High/Critical CVEs, update it (pinned tag, ideally with digest) and report it.

**Acceptance criteria**
- [ ] Only changed services build on a PR; all build when `common/` changes
- [ ] Trivy image and config scans pass; SARIF in the Security tab; SBOMs uploaded
- [ ] The cosign verification output and the Trivy digest are in the Task Report

---

### Task 2.7 — CI: publish images (main only)
**Branch:** `ci/p2-publish`

- Job `publish`: only on `push` to `main`, only after `build-test`, `secret-scan`, `sonar`, `dependency-check`, `e2e` and `images` succeed. Push the scanned images to GHCR with the commit-SHA tag. `packages: write` on this job only. Never rebuild between scan and push (push the exact scanned image, or rebuild deterministically and compare digests).
- **Sign each image** with cosign keyless (`id-token: write` on this job only) and attach the SBOM as an attestation.
- Document in `docs/ci/README.md` how to verify an image's signature and SBOM.

**Acceptance criteria**
- [ ] After merge, SHA-tagged images appear under the repo's Packages
- [ ] `cosign verify` succeeds for a published image (command and output in the report)

---

### Task 2.8 — Supply chain and code-scanning hardening
**Branch:** `ci/p2-hardening`

- `.github/dependabot.yml` (refined 2026-12-17): Maven (`/`), GitHub Actions (`/`), npm (`/tests/e2e`) and Docker (`/deploy/base-images`), weekly Monday 06:00 Asia/Colombo, one minor+patch group per ecosystem, majors separate; Spring Boot minor/major, Spring Cloud and Spring Cloud AWS majors, Java and PostgreSQL majors ignored, each with a reason. Commit prefixes `deps` / `ci` with scope.
- Base images pinned once in `deploy/base-images/Dockerfile` (never built, read by Dependabot). Service Dockerfiles use `ARG BASE_IMAGE` with no default; Compose, `scripts/build-images.sh` (via `scripts/compose.sh`) and CI derive from the pin file through `scripts/base-images.py` (CI gets the ECR Public mirror, same digest). `docker-compose.ci.yml` is removed. A Dependabot bump of a base image must pass CI with no other edit. `scripts/ci-check-base-images.py` guards it (`--remote` asks ECR Public for the digests).
- CodeQL (`.github/workflows/codeql.yml`, advanced setup, SHA-pinned): `java-kotlin` with `build-mode: none` and `actions`, on PRs, `main` and weekly; `security-events: write` on that job only.
- Workflow linting (changed from "actionlint from a digest-pinned image"): job `workflow-lint`: actionlint release binary checked against a SHA-256 in `scripts/ci-actionlint.sh` (no Docker Hub image), plus shellcheck over `scripts/**/*.sh`.
- `CODEOWNERS` (`* @Akthar-Farvees` plus explicit sensitive paths) and `SECURITY.md` (private vulnerability reporting).
- `docs/ci/README.md`: the pipeline diagram (Mermaid), a job/tool/gate/evidence table, the pinning policy and how to bump each manual pin (cite the March 2026 Trivy incident), the suppression policy, secrets, and how to handle a Dependabot PR.

**Acceptance criteria**
- [ ] Dependabot, CodeQL and actionlint active; diagram renders on GitHub

---

### Task 2.9 — Prove the gates fail (negative tests)
**Branch:** none (the agent prepares changes; I create throwaway branches)

Prepare four small, self-contained changes, each as a patch file under `/tmp` plus step-by-step instructions for me to apply each on its own throwaway branch, push, open a PR, screenshot the failing check, then close the PR **without merging** and delete the branch:
1. **Vulnerable dependency** → Dependency-Check fails (CVSS ≥ 7).
2. **Fake secret** → Gitleaks fails. Use a pattern Gitleaks detects but that is not a real credential. If GitHub push protection blocks the push instead, that is also valid evidence: screenshot it.
3. **Quality gate** → SonarQube fails (an untested class with a security issue).
4. **Vulnerable base image** → Trivy image scan fails (an old, CVE-laden base image tag).

**Acceptance criteria**
- [ ] Four patches and instructions; each predicted failure is described

---

### Task 2.10 — Phase 2 exit and evidence
**Branch:** `docs/p2-exit-evidence`

- Tell me which checks to mark as **required status checks** in the `protect-main` ruleset (exact check names).
- Create `docs/evidence/phase-2/README.md`: pipeline diagram link, a table of every stage (tool, version, pinned SHA or digest, gate threshold, evidence link), results from `main` (all green), the four negative-test outcomes with screenshot names, Security tab status, published image and signature verification, Dependabot status, and a screenshot checklist for me.
- Add "Deviations from the plan" and "Open items for Phase 3" sections, carrying forward the Phase 1 items.
- Update the plan's Phase 2 checklist status in `docs/plan.md`.

**Acceptance criteria**
- [ ] Every Phase 2 exit criterion in `docs/plan.md` has evidence
- [ ] Required status checks listed for me to enable

🛑 **CHECKPOINT PHASE 2 EXIT** — stop. Phase 3 (AWS) starts only after I confirm.
