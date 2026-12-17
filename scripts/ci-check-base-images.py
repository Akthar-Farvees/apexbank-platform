#!/usr/bin/env python3
"""Checks that the CI base images are the same images as the ones the repository pins for local use.

CI pulls the Docker Official Images (eclipse-temurin, postgres) from AWS ECR Public instead of Docker Hub
(docs/ci/containers.md). This guard fails when the two have drifted apart: the CI reference must be the ECR Public
mirror of the same repository, with the same tag, and the same sha256 digest as the Dockerfiles. The postgres tag in
Compose has no digest, so only the repository and tag are compared. Run from anywhere: python3 -I scripts/ci-check-base-images.py
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MIRROR = "public.ecr.aws/docker/library/"
errors = []


def ci_value(name):
    m = re.search(rf"^  {name}: (\S+)$", (ROOT / ".github/workflows/ci.yml").read_text(), re.M)
    if not m:
        errors.append(f"{name} is not set in the env block of .github/workflows/ci.yml")
        return None
    return m.group(1)


def split(ref):
    m = re.fullmatch(r"(?P<repo>[^:@]+(?:/[^:@]+)*):(?P<tag>[^@]+)(?:@(?P<digest>sha256:[0-9a-f]{64}))?", ref)
    return m.groupdict() if m else None


ci_temurin = ci_value("CI_BASE_IMAGE")
ci_postgres = ci_value("CI_POSTGRES_IMAGE")

dockerfile_refs = set()
for df in sorted(ROOT.glob("services/*/Dockerfile")):
    m = re.search(r"^ARG BASE_IMAGE=(\S+)$", df.read_text(), re.M)
    if not m:
        errors.append(f"{df.relative_to(ROOT)}: no 'ARG BASE_IMAGE=' default")
        continue
    dockerfile_refs.add(m.group(1))
if len(dockerfile_refs) != 1:
    errors.append(f"the Dockerfiles do not share one BASE_IMAGE default: {sorted(dockerfile_refs)}")

compose = re.search(r"^    image: (postgres:\S+)$", (ROOT / "deploy/local/docker-compose.yml").read_text(), re.M)
if not compose:
    errors.append("no postgres image in deploy/local/docker-compose.yml")


def check(label, ci_ref, local_ref, need_digest_equal):
    if not ci_ref or not local_ref:
        return
    c, l = split(ci_ref), split(local_ref)
    if not c or not l:
        errors.append(f"{label}: cannot parse '{ci_ref}' or '{local_ref}'")
        return
    if not ci_ref.startswith(MIRROR) or ci_ref[len(MIRROR):].split(":")[0] != l["repo"]:
        errors.append(f"{label}: CI image must be {MIRROR}{l['repo']}:<tag>@sha256:<digest>, got '{ci_ref}'")
    if c["tag"] != l["tag"]:
        errors.append(f"{label}: CI tag '{c['tag']}' differs from the local tag '{l['tag']}'")
    if not c["digest"]:
        errors.append(f"{label}: the CI image must be pinned by digest")
    if need_digest_equal and c["digest"] != l["digest"]:
        errors.append(f"{label}: CI digest {c['digest']} differs from the Dockerfile digest {l['digest']}")


if dockerfile_refs:
    check("eclipse-temurin", ci_temurin, next(iter(dockerfile_refs)), True)
if compose:
    check("postgres", ci_postgres, compose.group(1), False)

for e in errors:
    print(f"::error::{e}")
if errors:
    sys.exit(1)
print("CI base images match the pinned local images: eclipse-temurin (tag and digest), postgres (tag, digest pinned)")
