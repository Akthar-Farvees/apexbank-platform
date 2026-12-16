# End-to-end job (`e2e`)

Task 2.5. Runs the golden path (AGENTS.md Section 10) against the real stack on every pull request and every push
to `main`, after `build-test`.

## What it does

1. `scripts/gen-jwt-keys.sh` and `scripts/init-local-env.sh` create a new RSA key pair and new random passwords
   on the runner. Nothing comes from the repository or from GitHub secrets, so the job also runs for pull
   requests from forks. The generated values are also registered with `::add-mask::`.
2. `scripts/ci-jars.sh restore` puts the six jars from the `service-jars` artifact of this run (built and tested by
   `build-test`) into `services/*/target/`, after checking their checksums. `docker compose up -d --build --wait`
   then builds the six images from them, without Maven, and waits until every service reports healthy.
3. `scripts/golden-path.sh` installs Newman with `npm ci --ignore-scripts` from `tests/e2e/package-lock.json` (see
   below), runs it and then
   `scripts/check-ledger.sh`. It writes `newman/golden-path.txt`, `newman/golden-path.xml` and `newman/ledger.txt`.
4. `scripts/ci-e2e-summary.py` writes requests, assertions, failed assertions and the ledger result
   (`UNBALANCED: n`) to the job summary.
5. `down -v --remove-orphans` runs last, also after a failure or a cancel.

## Newman is locked

`tests/e2e/package.json` (private) names one dependency, `newman` 6.2.3 exactly. `tests/e2e/package-lock.json`
(lockfileVersion 3) pins all 142 packages of its tree, each with a version, the npm registry URL and an integrity
hash; `npm ci` fails if the lockfile and `package.json` disagree or a hash does not match. `--ignore-scripts` means
no package can run code at install time (none of them declares an install script). The tree goes to the git-ignored
`tests/e2e/node_modules`, and `golden-path.sh` runs `tests/e2e/node_modules/.bin/newman`. The runner's own Node
and npm are used (no `setup-node`). To update Newman: change the version in `package.json`, run
`npm install --package-lock-only --ignore-scripts` in `tests/e2e`, and review the lockfile diff in the PR.

## Vulnerable dependencies of Newman (overrides)

Newman 6.2.3 is the newest release (checked 2026-12-16), and its tree contains packages with published
advisories. Dependabot reported 55 open alerts, all in `tests/e2e/package-lock.json`. Policy:

1. First look for a newer Newman release that fixes them. If there is none:
2. Raise each vulnerable package with an npm `overrides` entry in `tests/e2e/package.json`, to the **smallest
   patched version** (the highest `first_patched_version` among its alerts). The override applies to every copy
   in the tree, including nested ones (`qs`, `uuid` and `semver` had several).
3. Regenerate the lockfile (`npm install --package-lock-only --ignore-scripts`), then check `npm ci
   --ignore-scripts`, `npm audit --omit=dev` and the full golden path (56 assertions, `UNBALANCED: 0`). An
   override that breaks Newman is removed, and the alert is dismissed in GitHub with the reason below.
4. Remove an override when Newman's own tree no longer needs it.

| Package | Override | Was | Alerts fixed |
|---|---|---|---|
| node-forge | 1.4.4 | 1.3.1 | 2, 3, 4, 10-13, 33-54 (29) |
| handlebars | 4.7.10 | 4.7.8 | 14-21, 29-31 (11) |
| qs | 6.16.1 | 6.14.4, 6.5.6 | 5, 24, 26, 27, 32 (5) |
| lodash | 4.18.0 | 4.17.21 | 6, 22 (2) |
| flatted | 3.4.2 | 3.2.6 | 8, 9 (2) |
| underscore | 1.13.8 | 1.12.1 | 7 |
| uuid | 11.1.1 | 8.3.2, 3.4.0 | 23 |
| semver | 7.8.6 | 7.6.3, 7.5.4 | 55 |
| jose | 4.15.5 | 4.14.4 | 1 |
| csv-parse | 7.0.2 | 4.16.3 | 28 |

### Not fixed: `@faker-js/faker` (alert 25, high, GHSA-qxc2-j82w-r537)

`postman-collection` uses faker 5.5.3 for `{{$randomCity}}` and similar dynamic variables. The first patched
version is 10.5.0, and faker removed `faker.address` in v8, so with 10.5.0 Newman fails at start-up
(`TypeError: Cannot read properties of undefined (reading 'city')` in `postman-collection`). No patched
release exists in a compatible major. The override was tried and removed. `npm audit` therefore still lists faker
and the three Postman packages that depend on it (`postman-collection`, `postman-runtime`, `postman-sandbox`,
plus `newman`), all because of this one advisory.

Risk: the flaw is code execution through `helpers.fake` with attacker-controlled template text. The golden path
never calls it (the collection uses no `{{$random...}}` variables and no external collection is run), Newman is a
test-only tool that never ships in an image, runs on a throwaway runner or the developer's machine against
`localhost`, and the job has no secrets (keys and passwords are generated per run).
Revisit when Newman moves past faker 5.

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

`timeout-minutes: 20`. A normal run is expected to take 4 to 8 minutes (an estimate: adjust it after the first runs
on GitHub): jar download under 1, image builds 1 to 2 (the Dockerfiles only extract the jar's layers), stack start
1 to 2, Newman and the ledger check 1 to 2. The build and start step has its own limit of 10 minutes and the golden
path 8, so that a stalled pull or a service that never becomes healthy fails in the step that caused it.

## Images are built from the tested jars

The Dockerfiles do not run Maven (AGENTS.md Section 9.1). `build-test` runs `./mvnw -B -C verify`, collects
`services/<service>/target/<service>-*.jar` with their SHA-256 sums into the artifact `service-jars`, and this job
(and `images`) downloads that artifact, verifies the sums and builds the images from the same files. So the image
contains the jar that the tests ran against, and no job besides `build-test` and `dependency-check` talks to Maven
Central. Details: [containers.md](containers.md).

## Run it locally

```bash
./scripts/gen-jwt-keys.sh && ./scripts/init-local-env.sh       # once
./scripts/build-images.sh                                      # Maven jars, then the images
docker compose -f deploy/local/docker-compose.yml --env-file deploy/local/.env up -d --wait
./scripts/golden-path.sh
python3 scripts/ci-e2e-summary.py                              # the job summary
./scripts/ci-check-no-secrets.sh newman                        # the upload guard
```
