# ADR-0001: Host the microservices on Amazon ECS with AWS Fargate

- **Status:** Proposed
- **Date:** 2026-12-10

## Context

The on-premises monolith runs out of threads and database connections when traffic rises by 3,000% (about 31 times normal) on salary days and during festivals. We are splitting it into six Spring Boot services and need somewhere to run them that scales each one separately.

## Decision Drivers

- Scale out fast enough for a 3,000% spike, and scale back afterwards to control cost
- 99.99% availability target across Availability Zones
- Little operational work for a small student team
- Clear split of security duties (Shared Responsibility Model)

## Considered Options

1. **Amazon ECS on AWS Fargate** (containers, serverless compute)
2. **Amazon EC2 virtual machines** (IaaS)
3. **Amazon ECS Express Mode** (preset ECS on Fargate provisioning)
4. **Amazon EKS** (managed Kubernetes)

| | ECS on Fargate | EC2 VMs | ECS Express Mode | EKS |
|---|---|---|---|---|
| Unit of scaling | Task, per service | Whole VM | Task, per service | Pod, plus nodes unless on Fargate |
| Time to add capacity | Pull image, start JVM | Boot OS, configure, start JVM | Same as Fargate | Pod start, longer if a node is needed |
| Capacity planning | Task limits only | Instance types, fleet size, spare headroom | Task limits only | Node groups and pod limits |
| OS and host patching | AWS | ApexBank | AWS | AWS control plane; nodes depend on mode |
| Network and release control | High, defined by us | Highest, all self-built | Preset load balancer and canary deployment | Highest, with most to learn |
| Cost shape | Per vCPU and memory while tasks run, plus ALB | Per instance, including idle headroom | No extra charge; pay for the Fargate and ALB it creates | Fargate or nodes plus a cluster fee |

## Why containers scale better than VMs for a 3,000% spike

- **Start-up:** a new VM must boot an operating system before the application starts. A Fargate task only needs the image pulled and the JVM started, so it follows a rising load more closely.
- **Granularity:** VMs scale the whole machine. Tasks let payment-service and the gateway grow while customer-service stays small.
- **Idle cost:** surviving the spike on VMs means keeping spare instances running all month, or accepting a slow reaction. Tasks are paid for only while they run.
- **Consistency:** the same immutable image runs everywhere, so new capacity is identical to existing capacity.

## Decision Outcome

Chosen: **ECS on Fargate**, defined in Terraform. It gives per-service auto scaling across three Availability Zones and built-in blue/green deployment, with no servers to patch. Express Mode is quicker to set up, but its presets give less control than our design needs (private services, one public gateway, Service Connect). EKS adds Kubernetes work that six services do not justify.

AWS App Runner is excluded because it closed to new customers on 30 April 2026.

## Consequences

- AWS patches hosts and the container runtime. ApexBank still owns images, code, IAM and network rules.
- Target-tracking scaling reacts after load rises, and a JVM takes time to start. For known salary days and festivals, scheduled scaling should raise the minimum task count in advance.
- **Assumption:** max tasks (starting values in `docs/plan.md`, e.g. payment-service 2 to 30) are validated by the Phase 6 load test and raised if per-task capacity requires it.
- More tasks mean more database connections, so the database can become the next limit (see [ADR-0002](0002-database-per-service.md)).
- ECS task definitions are AWS-specific. The container images remain portable.
