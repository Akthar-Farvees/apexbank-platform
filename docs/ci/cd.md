# Continuous deployment

[`cd.yml`](../../.github/workflows/cd.yml) deploys to Amazon ECS on Fargate (cluster `apexbank`, `ap-southeast-2`)
what [CI](README.md) built, tested, scanned and [signed](publish.md). Nothing is rebuilt.

```mermaid
flowchart LR
  CI[CI on main<br/>succeeded] --> A{Approval<br/>environment prod}
  A --> F[Find images<br/>tagged with the commit]
  F -->|none| N[Nothing to deploy]
  F --> V[cosign verify<br/>by digest]
  V --> D[New task definition<br/>revision, update service]
  D --> S[Wait until stable] --> G[Golden path]
  D -.->|tasks do not get healthy| R[Circuit breaker<br/>rolls back]
```

1. **Trigger.** A finished CI run on `main` that succeeded and was started by a push. Pull requests and manual CI runs
   never deploy. One deployment runs at a time (`concurrency: cd`).
2. **Approval.** The job uses the GitHub environment `prod`, so it waits for a reviewer. AWS trusts only jobs of that
   environment, through OpenID Connect: no AWS keys are stored in GitHub.
3. **Verify.** The images tagged with the commit are resolved to digests. `cosign verify` accepts only a signature made
   by `ci.yml` on `main` for that commit. All are verified before the job signs in to AWS.
4. **Deploy.** For each published service, the current task definition is copied with only the image replaced by
   `ghcr.io/...@sha256:...`. Internal services are updated first, `api-gateway` last. ECS replaces tasks one for one,
   starting the new one before stopping the old one.
5. **Check.** The job waits for the services to be stable, then runs the golden path (AGENTS.md Section 10) against the
   public URL. A first failure is retried once after 30 s. The job summary shows the commit, the digests and the result.

## Rollback

Every service has the ECS deployment circuit breaker with `rollback = true`. When new tasks keep failing to start or to
pass their health check, ECS goes back to the last revision that completed. A rolled-back service is "stable" again, so
the job also compares each service's revision with the one it registered, and fails if they differ.

Limits:

- The circuit breaker works per service. The others keep their new image.
- A failing golden path does **not** roll back: the tasks are healthy but behave wrongly. Roll back by hand with
  `aws ecs update-service --cluster apexbank --service <name> --task-definition apexbank-<name>:<previous revision>`.
- GitHub keeps only one waiting run per concurrency group. A third commit replaces the waiting second one, so a service
  that only the second one published is not deployed until it changes again, or that CD run is started again.
- The revision is copied from the running one, so a Terraform change to a task definition (a new environment variable,
  say) is not picked up here; deploy it as in [infra/main](../../infra/main/README.md).

## Setup (once, by a human)

- `terraform apply` in `infra/main` gives the role `apexbank-github-deploy` its permissions.
- GitHub environment `prod`: required reviewer, deployment branch `main`.
- Variables (repository or `prod` environment): `AWS_DEPLOY_ROLE_ARN`, `AWS_REGION` (`ap-southeast-2`), `APP_URL`
  (`terraform output app_url`).
