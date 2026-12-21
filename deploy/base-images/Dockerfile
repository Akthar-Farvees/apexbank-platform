# THE ONE PLACE where the base images are pinned. This file is never built: it is only read.
#
#   - Dependabot (docker ecosystem, directory /deploy/base-images) raises a pull request when a tag or digest moves.
#   - scripts/base-images.py reads the FROM lines below and gives every consumer the same reference: the service
#     Dockerfiles (ARG BASE_IMAGE), Docker Compose (BASE_IMAGE, POSTGRES_IMAGE), scripts/build-images.sh and CI.
#     CI asks for the AWS ECR Public mirror (same repository, tag and digest), because Docker Hub blocks the
#     runners' shared addresses (docs/ci/containers.md).
#
# Keep exactly one FROM line per image, in the form `FROM <name>:<tag>@sha256:<digest> AS <alias>` (the aliases
# `temurin` and `postgres` are looked up by name). The digest decides what is used; the tag tells a reader the release.
# Do not copy these references anywhere else: scripts/ci-check-base-images.py fails on a second copy.
FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25 AS temurin
FROM postgres:16.16-alpine3.24@sha256:39c81b2e7ff2cfdfbe6397eb75bffe03963fe596e17cfe73c0836fc6a8a79ca3 AS postgres
# A scanner reads this file as a Dockerfile; the user line is for it (the file is never built).
USER 10001
