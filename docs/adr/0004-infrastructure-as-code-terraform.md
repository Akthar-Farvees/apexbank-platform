# ADR-0004: Define infrastructure with Terraform

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

Phase 3 needs a network, load balancer, ECS services, databases, secrets and IAM roles, and Phase 5 needs a copy in a second region for disaster recovery. Building by hand in the console cannot be reviewed or repeated.

## Decision Drivers

- Reproducible environments, including the DR region
- Changes reviewed in pull requests before they are applied
- Static security scanning of the infrastructure
- A learning curve the team can manage

## Considered Options

1. **Terraform** (HCL)
2. **AWS CloudFormation** (YAML/JSON)
3. **AWS CDK in Java** (generates CloudFormation)

| | Terraform | CloudFormation | CDK (Java) |
|---|---|---|---|
| Language | HCL, a new language | Verbose YAML | Java, same as the services |
| State | We manage it | AWS manages it | AWS manages it (via CloudFormation) |
| Preview | `terraform plan` | Change sets | `cdk diff` |
| Rollback on failure | No automatic rollback | Automatic | Automatic |
| Multi-region | Provider aliases | StackSets or repeated stacks | Several stacks in code |
| Beyond AWS | Yes | No | No |

## Decision Outcome

Chosen: **Terraform**. The plan output is easy to review in a pull request, modules can be reused for the second region, and Trivy can scan the configuration. CDK in Java is a reasonable alternative; CloudFormation is rejected mainly for its verbosity.

## Consequences

- State must be kept in an S3 bucket that is versioned, encrypted, private and locked against concurrent writes.
- **State can contain secret values.** Access to it must be restricted, and secrets such as the JWT private key should be created outside Terraform, or by a method that does not store them in state.
- A failed apply can leave resources partly created and needs a follow-up apply.
- Console changes cause drift; `terraform plan` should show none before a release.
- No Terraform is written before Phase 3.
