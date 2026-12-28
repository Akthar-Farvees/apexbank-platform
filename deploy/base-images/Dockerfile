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
FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:d8c4be3c3bfbb003cf84ce7ad32dd73533cee8f21bd8a0a1f9a38eaddcdfd443 AS temurin
FROM postgres:16.16-alpine3.24@sha256:42914b05f8e415ea80eb523e0e969468b03c9275dbe9de3fe7d465d2b0f3b7c9 AS postgres
# A scanner reads this file as a Dockerfile; the user line is for it (the file is never built).
USER 10001
