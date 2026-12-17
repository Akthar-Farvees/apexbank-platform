#!/usr/bin/env python3
"""Reads the base image pins from deploy/base-images/Dockerfile, the only place where they are written down.

  scripts/base-images.py env [--mirror]        BASE_IMAGE=... and POSTGRES_IMAGE=..., one per line (KEY=value)
  scripts/base-images.py get <alias> [--mirror]  one reference: temurin or postgres

Without --mirror the references are the Docker Hub ones from the pin file (local development). With --mirror they are
the AWS ECR Public mirror of the same Docker Official Image: the same repository, tag and digest, other registry host
(CI, because Docker Hub blocks the runners' addresses; docs/ci/containers.md). A digest names its content, so both
registries must serve the same image: `scripts/ci-check-base-images.py --remote` checks that the mirror has it.
Run with `python3 -I`; there is no dependency outside the standard library.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PIN_FILE = ROOT / "deploy/base-images/Dockerfile"
MIRROR = "public.ecr.aws/docker/library/"
# Alias in the pin file -> the environment variable that carries the reference to Compose and the build
VARIABLES = {"temurin": "BASE_IMAGE", "postgres": "POSTGRES_IMAGE"}
REFERENCE = re.compile(r"(?P<name>[a-z0-9][a-z0-9._-]*):(?P<tag>[A-Za-z0-9_][A-Za-z0-9._-]*)@(?P<digest>sha256:[0-9a-f]{64})")


def read_pins(pin_file=PIN_FILE):
    """Returns {alias: {"name", "tag", "digest"}}; raises ValueError when the file is not in the expected form."""
    pins = {}
    for line in pin_file.read_text().splitlines():
        if not line.startswith("FROM "):
            continue
        m = re.fullmatch(r"FROM (?P<ref>\S+) AS (?P<alias>[a-z]+)", line.strip())
        ref = REFERENCE.fullmatch(m.group("ref")) if m else None
        if not m or not ref:
            raise ValueError(f"{pin_file}: not '<name>:<tag>@sha256:<digest> AS <alias>': {line!r}")
        if m.group("alias") in pins:
            raise ValueError(f"{pin_file}: the alias {m.group('alias')!r} appears twice")
        pins[m.group("alias")] = ref.groupdict()
    missing = sorted(set(VARIABLES) - set(pins))
    extra = sorted(set(pins) - set(VARIABLES))
    if missing or extra:
        raise ValueError(f"{pin_file}: expected the aliases {sorted(VARIABLES)}, missing {missing}, unexpected {extra}")
    return pins


def reference(pin, mirror):
    """The image reference for one pin: Docker Hub (as written in the pin file) or the ECR Public mirror."""
    ref = f"{pin['name']}:{pin['tag']}@{pin['digest']}"
    return MIRROR + ref if mirror else ref


def main(argv):
    mirror = "--mirror" in argv
    args = [a for a in argv if a != "--mirror"]
    try:
        pins = read_pins()
    except (OSError, ValueError) as e:
        print(f"base-images: {e}", file=sys.stderr)
        return 1
    if len(args) == 1 and args[0] == "env":
        for alias, variable in VARIABLES.items():
            print(f"{variable}={reference(pins[alias], mirror)}")
        return 0
    if len(args) == 2 and args[0] == "get" and args[1] in VARIABLES:
        print(reference(pins[args[1]], mirror))
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
