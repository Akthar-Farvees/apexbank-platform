# SonarQube Cloud

The `build-test` job in [`ci.yml`](../../.github/workflows/ci.yml) analyses all modules after `./mvnw -B -C verify`, using the JaCoCo XML reports from that build. It waits for the quality gate, so a failed gate fails the job.

## What CI needs

| Name | Kind | Value |
|---|---|---|
| `SONAR_TOKEN` | repository secret | a SonarQube Cloud token; passed only to the analysis step |
| `SONAR_ORGANIZATION` | repository variable | the organization key |
| `SONAR_PROJECT_KEY` | repository variable | the project key |

Automatic Analysis must stay off.

Only a pull request from a fork skips the analysis, with a notice, because GitHub gives it no secrets; check its analysis on `main` after the merge. Every other run without `SONAR_TOKEN` fails. That includes pull requests from Dependabot, which cannot read Actions secrets: they need `SONAR_TOKEN` added as a Dependabot secret too.

## Quality gate

The project uses the built-in **Sonar way** gate, because custom quality gates are not available on our plan. There is nothing to configure. All its conditions are on **new code**:

| Requirement | Sonar way condition |
|---|---|
| Coverage at least 70% | coverage at least 80% (stricter) |
| No new vulnerabilities | Security Rating A |
| No new Blocker or Critical bugs | Reliability Rating A, so no new bug of any severity (stricter) |
| All security hotspots reviewed | 100% of new hotspots reviewed |
| Duplication at most 3% | duplicated lines at most 3% |
| (not required) | Maintainability Rating A |

The JaCoCo check in the Maven build stays at 70% per module.

## New code definition

Open the project, then **Administration** > **New Code**, and check that a definition is set; without one the gate is not computed. **Previous version** is the current setting. The project version is always `0.1.0-SNAPSHOT`, so on `main` this counts everything since the first analysis; **Number of days** (30) is the alternative. A pull request's new code is its own changes.

## Small changes

By default SonarQube Cloud ignores the coverage and duplication conditions until there are at least 20 new lines. Keep this in mind when testing that the gate fails.

## Coverage exclusions

`sonar.coverage.exclusions` in the parent POM matches the JaCoCo exclusions (`*Application`, `config`, `api/dto`). Change both together.

## Accepted risk: the analysis engine

`sonar-maven-plugin` is pinned, but it downloads the analysis engine from SonarQube Cloud at run time. The engine version is chosen by the server, so it cannot be pinned, and it runs in the step that holds `SONAR_TOKEN`. We accept this risk: it is how SonarQube Cloud works, the download comes from Sonar over HTTPS, and only the analysis step receives the token.
