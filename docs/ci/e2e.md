# End-to-end job (`e2e`)

Task 2.5. Runs the golden path (AGENTS.md Section 10) against the real stack on every pull request and every push
to `main`, after `build-test`.

## What it does

1. `scripts/gen-jwt-keys.sh` and `scripts/init-local-env.sh` create a new RSA key pair and new random passwords
   on the runner. Nothing comes from the repository or from GitHub secrets, so the job also runs for pull
   requests from forks. The generated values are also registered with `::add-mask::`.
2. `docker compose up -d --build --wait` builds the six images and waits until every service reports healthy.
3. `scripts/golden-path.sh` installs Newman with `npm ci --ignore-scripts` from `tests/e2e/package-lock.json` (see
   below), runs it and then
   `scripts/check-ledger.sh`. It writes `newman/golden-path.txt`, `newman/golden-path.xml` and `newman/ledger.txt`.
4. `scripts/ci-e2e-summary.py` writes requests, assertions, failed assertions and the ledger result
   (`UNBALANCED: n`) to the job summary.
5. `down -v --remove-orphans` runs last, also after a failure or a cancel.

## Newman is locked

`tests/e2e/package.json` (private) names one dependency, `newman` 6.2.3 exactly. `tests/e2e/package-lock.json`
(lockfileVersion 3) pins all 149 packages of its tree, each with a version, the npm registry URL and an integrity
hash; `npm ci` fails if the lockfile and `package.json` disagree or a hash does not match. `--ignore-scripts` means
no package can run code at install time (none of them declares an install script). The tree goes to the git-ignored
`tests/e2e/node_modules`, and `golden-path.sh` runs `tests/e2e/node_modules/.bin/newman`. The runner's own Node
and npm are used (no `setup-node`). To update Newman: change the version in `package.json`, run
`npm install --package-lock-only --ignore-scripts` in `tests/e2e`, and review the lockfile diff in the PR.

## Artifacts and secrets

| Artifact | When | Kept |
|---|---|---|
| `e2e-newman` (JUnit XML, CLI text, ledger result) | always | 14 days |
| `e2e-compose-logs` (one file per service, plus `docker compose ps -a`) | only after a failure | 7 days |

Before each upload, `scripts/ci-check-no-secrets.sh` searches the files for: every `*_PASSWORD` and `*_SECRET`
value of the run, every line of the JWT private key, a PEM private key header, a JWT, and an `Authorization:
Bearer|Basic` value. A match fails the step and the upload is skipped. The script prints file names only, never
the matched text. Services do not log these values by design (AGENTS.md Section 3); the guard makes sure that a
regression cannot publish one.

## Timeout

`timeout-minutes: 30`. A normal run is expected to take 10 to 15 minutes (an estimate: adjust it after the first runs on GitHub): image builds 4 to 8 (the first build of a run
downloads Maven's repository once; the six builds share it), stack start 1 to 2, Newman and the ledger check
about 1. Measured locally with a cold build cache: 573 s for all six images. The build and start step has its own
limit of 20 minutes and the golden path 8, so that a stalled download or a service that never becomes healthy
fails in the step that caused it. 30 is long enough for a slow Maven Central and short enough to stop a hang.

## Image build cache and Maven retries

Each service Dockerfile mounts a BuildKit cache at `/root/.m2` (`--mount=type=cache,target=/root/.m2,sharing=locked`).
The six builds of one `docker compose build` share it, so Maven downloads each artifact once instead of six times.
`sharing=locked` lets one build write at a time, which avoids two Maven processes writing the same repository
files; the cost is that the Maven steps of the six builds run one after the other. The cache is not part of the
image, and a fresh runner starts with an empty one.

`MAVEN_ARGS` sets the resolver to retry a failed download 5 times, to wait at most 20 s to connect and 60 s for
data (the default read timeout is 30 minutes). Each Maven call is also repeated up to 3 times with a pause, which
covers timeouts; artifacts already downloaded stay in the cache, so a repeat continues where the last one stopped.

## Run it locally

```bash
./scripts/gen-jwt-keys.sh && ./scripts/init-local-env.sh       # once
docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env up -d --build --wait
./scripts/golden-path.sh
python3 scripts/ci-e2e-summary.py                              # the job summary
./scripts/ci-check-no-secrets.sh newman                        # the upload guard
```
