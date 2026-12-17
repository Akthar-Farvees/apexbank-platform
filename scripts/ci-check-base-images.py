#!/usr/bin/env python3
"""Checks that every consumer of the base images resolves them from the one pin file.

The base images (eclipse-temurin, postgres) are pinned once, by tag and digest, in deploy/base-images/Dockerfile,
where Dependabot updates them (docs/ci/README.md). Everything else derives from it: scripts/base-images.py hands the
reference to Compose, scripts/build-images.sh and CI, which asks for the AWS ECR Public mirror of the same image
because Docker Hub blocks the runners (docs/ci/containers.md). This guard fails when:

  - a service Dockerfile has a default for BASE_IMAGE, or a FROM that is not ${BASE_IMAGE};
  - Compose does not take BASE_IMAGE / POSTGRES_IMAGE from the environment (no literal, no default);
  - the workflow carries its own copy of a reference instead of calling scripts/base-images.py;
  - the pinned digest (or an image reference) appears anywhere but the pin file;
  - the mirror reference differs from the pin in anything but the registry host.

  python3 -I scripts/ci-check-base-images.py            offline checks (a pull request that bumps a pin runs them)
  python3 -I scripts/ci-check-base-images.py --remote   also asks ECR Public whether it serves each pinned digest. Docker
                                                        Hub and the mirror can differ for some hours after a release: then
                                                        the check fails with that explanation, and a re-run later passes.
"""
import importlib.util
import re
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
errors = []

# The helper has a hyphen in its name, so it is loaded by path (and leaves no __pycache__ behind)
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location("base_images", ROOT / "scripts/base-images.py")
base_images = importlib.util.module_from_spec(spec)
spec.loader.exec_module(base_images)


def error(message):
    errors.append(message)


def rel(path):
    return str(path.relative_to(ROOT))


try:
    pins = base_images.read_pins()
except (OSError, ValueError) as e:
    print(f"::error::{e}")
    sys.exit(1)

# 1. The service Dockerfiles take the image from the build argument and have no default
dockerfiles = sorted(ROOT.glob("services/*/Dockerfile"))
if len(dockerfiles) != 6:
    error(f"expected 6 service Dockerfiles, found {len(dockerfiles)}")
for df in dockerfiles:
    lines = [l.strip() for l in df.read_text().splitlines()]
    args = [l for l in lines if re.match(r"ARG\s+BASE_IMAGE\b", l)]
    if args != ["ARG BASE_IMAGE"]:
        error(f"{rel(df)}: expected a single 'ARG BASE_IMAGE' without a default, found {args or 'none'}")
    froms = [l for l in lines if l.startswith("FROM ")]
    if not froms or any(not re.fullmatch(r"FROM \$\{BASE_IMAGE\}( AS \w+)?", f) for f in froms):
        error(f"{rel(df)}: every FROM must be 'FROM ${{BASE_IMAGE}}', found {froms}")

# 2. Compose takes both references from the environment, with no default
compose_text = (ROOT / "deploy/local/docker-compose.yml").read_text()
if not re.search(r"^    image: \$\{POSTGRES_IMAGE:\?[^}]+\}$", compose_text, re.M):
    error("deploy/local/docker-compose.yml: the postgres image must be '${POSTGRES_IMAGE:?message}' (no default)")
builds = len(re.findall(r"^    build:$", compose_text, re.M))
args = len(re.findall(r"^        BASE_IMAGE: \$\{BASE_IMAGE:\?[^}]+\}$", compose_text, re.M))
if builds != 6 or args != 6:
    error(f"deploy/local/docker-compose.yml: expected 6 builds with 'BASE_IMAGE: ${{BASE_IMAGE:?message}}', found {builds} builds, {args} args")

# 3. The workflow resolves the references from the pin file and holds no copy
workflow = (ROOT / ".github/workflows/ci.yml").read_text()
if len(re.findall(r"scripts/base-images\.py env --mirror >> \"\$GITHUB_ENV\"", workflow)) < 2:
    error(".github/workflows/ci.yml: the images and e2e jobs must run 'python3 -I scripts/base-images.py env --mirror >> \"$GITHUB_ENV\"'")
if re.search(r"^\s+(CI_BASE_IMAGE|CI_POSTGRES_IMAGE|BASE_IMAGE|POSTGRES_IMAGE):\s*\S+", workflow, re.M):
    error(".github/workflows/ci.yml: it must not set a base image reference itself (use scripts/base-images.py)")
if "docker-compose.ci.yml" in workflow or (ROOT / "deploy/local/docker-compose.ci.yml").exists():
    error("deploy/local/docker-compose.ci.yml is gone: CI uses docker-compose.yml with BASE_IMAGE and POSTGRES_IMAGE set")

# 4. No second copy: the digests live in the pin file only, and no other file names one of the images with a tag
pin_file = base_images.PIN_FILE
tracked = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, capture_output=True, text=True, check=True).stdout.split("\0")
digests = [p["digest"] for p in pins.values()]
copies = re.compile(r"\b(eclipse-temurin|postgres):[0-9]")
for name in filter(None, tracked):
    path = ROOT / name
    if path == pin_file or path.suffix in (".lock",) or "node_modules" in path.parts or not path.is_file():
        continue
    try:
        text = path.read_text()
    except (UnicodeDecodeError, OSError):
        continue
    for digest in digests:
        if digest in text:
            error(f"{name}: contains a pinned digest, which must be written only in {rel(pin_file)}")
    # Tag-only references in Java tests (Testcontainers) are a separate, documented matter; scripts and CI files are checked
    if re.match(r"(\.github/|deploy/|services/[^/]+/Dockerfile$|scripts/[^/]+\.sh$)", name) and copies.search(text):
        error(f"{name}: names a base image with a tag; it must come from {rel(pin_file)}")

# 5. The mirror differs from the pin in the registry host only
for alias, pin in pins.items():
    hub = base_images.reference(pin, mirror=False)
    ecr = base_images.reference(pin, mirror=True)
    if ecr != base_images.MIRROR + hub or "/" in pin["name"]:
        error(f"{alias}: the ECR reference '{ecr}' is not the pin '{hub}' with the mirror prefix (official images only)")

# 6. Optional: the mirror serves the pinned digests. Asking for a digest returns that digest if the registry has it,
# so the check is "does it exist". ECR Public rate limits anonymous callers ("Rate exceeded"): wait and retry.
def inspect(ref):
    for wait in (5, 20, None):
        result = subprocess.run(["docker", "buildx", "imagetools", "inspect", ref], capture_output=True, text=True)
        served = re.search(r"^Digest:\s+(sha256:[0-9a-f]{64})$", result.stdout, re.M)
        message = (result.stderr.strip().splitlines() or ["no output"])[-1]
        if result.returncode == 0 and served:
            return served.group(1), ""
        if wait is None or not re.search(r"(?i)rate exceeded|toomanyrequests|timeout|temporar|unavailable|5\d\d", message):
            return None, message
        time.sleep(wait)


if "--remote" in sys.argv[1:]:
    for alias, pin in pins.items():
        ecr = base_images.reference(pin, mirror=True)
        served, message = inspect(ecr)
        if served == pin["digest"]:
            print(f"ECR Public serves {alias}: {ecr}")
        elif re.search(r"(?i)not found|manifest unknown|no such", message):
            error(f"{alias}: ECR Public does not serve {ecr} yet ({message}). Docker Hub and ECR Public can differ for some "
                  f"hours after a release: re-run this job later. Do not edit the pin.")
        else:
            error(f"{alias}: could not ask ECR Public for {ecr} ({message}). Re-run this job; if it keeps failing, ECR Public is down.")

for e in errors:
    print(f"::error::{e}")
if errors:
    sys.exit(1)
print("Base images: every consumer resolves from deploy/base-images/Dockerfile; "
      + ", ".join(f"{a} {p['tag']}" for a, p in pins.items()))
