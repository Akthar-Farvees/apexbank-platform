# ADR-0008: AWS deployment target

- **Status:** Proposed
- **Date:** 2026-12-23

## Context

This is a university mini project, so the AWS deployment must be as simple as possible. The account limits it:

- **Free plan** only; the free credits are the whole budget.
- Region **ap-southeast-2** (Sydney), assigned by AWS and fixed.
- **No cross-Region** features.

## Decision

Run the six services on **ECS Fargate** (Spot, small tasks) with **RDS for PostgreSQL**, behind an internet-facing
**ALB** with **CloudFront** in front for HTTPS. Services talk over ECS Service Connect. Images are the existing public
GHCR ones. Terraform defines it all ([ADR-0004](0004-infrastructure-as-code-terraform.md)).

## Alternatives

- **EKS:** Kubernetes and a cluster fee are more than six services need.
- **EC2 virtual machines:** we would patch, place containers and scale them ourselves
  ([ADR-0001](0001-hosting-ecs-fargate.md)).

## What is deployed and what is only design

The student deployment is **small and Single-AZ**: a VPC with 2 AZs, one NAT instance and one RDS instance. The report
describes the production design (Multi-AZ, autoscaling, disaster recovery) **as design only**; none of it is deployed
or tested.

## Consequences

- The deployment does not meet the 99.99% availability target: Spot tasks can be interrupted, and the NAT instance and
  database are single points of failure.
- CloudFront reaches the ALB over plain HTTP. The ALB must accept traffic from CloudFront only, so clients cannot
  bypass HTTPS.
- Recovery in another region cannot be demonstrated.
