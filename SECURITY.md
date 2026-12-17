# Security policy

## Supported versions

Only the `main` branch is supported. This is a coursework project (OUSL Cloud Computing mini project): there are no
releases to back-port to, and the container images published from `main` are rebuilt on every change.

## Reporting a vulnerability

Please report it privately, using GitHub private vulnerability reporting: on the repository page open
**Security**, then **Report a vulnerability**. Do not open a public issue or pull request for a vulnerability, and do
not include real credentials or personal data in the report: describe where the secret is, not its value.

Include what you found, where (file, endpoint or workflow), how to reproduce it, and what you think the impact is.

## Scope

In scope:

- the Java services and the shared `common` module (authentication, authorisation, input validation, the ledger and
  idempotency logic);
- the API contracts in `contracts/openapi/`;
- the CI/CD pipeline in `.github/` and `scripts/`, and the container images built from this repository;
- secrets or credentials committed to the repository or its history.

Out of scope: findings in third-party software that have no effect here (report those upstream), denial of service by
volume against a laptop-scale deployment, missing hardening that this project documents as a later phase (see
`docs/plan.md`), and social engineering.

## What to expect

| Step | Target |
|---|---|
| Acknowledgement of your report | within 3 business days |
| Triage (confirmed or not, severity, plan) | within 7 days of the acknowledgement |

This is maintained by students, so fixes are best effort, but we will tell you what we decide and why.

## Controls in the pipeline

Every pull request and every push to `main` runs, in GitHub Actions (details in [docs/ci/README.md](docs/ci/README.md)):

- secret scanning (Gitleaks, plus GitHub secret scanning and push protection);
- CodeQL for the Java code and for the workflow files, and a lint of the workflows and shell scripts;
- build, tests with a coverage gate, and SonarQube Cloud analysis with a quality gate;
- OWASP Dependency-Check on the dependencies (build fails at CVSS 7 or higher) and Dependabot updates;
- Trivy scans of the container images (CRITICAL and HIGH, fixable) and of the Dockerfiles, with a CycloneDX SBOM per image;
- images are published only from `main` after every gate passed, signed with cosign (keyless) and attested with their SBOM;
- every GitHub Action is pinned to a commit SHA and every container image to a digest; workflow tokens are read-only
  unless a job needs more; there is no `pull_request_target`.
