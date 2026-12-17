#!/usr/bin/env python3
"""Misconfiguration check for the Compose file, because Trivy has no Compose scanner (docs/ci/containers.md).

  docker compose -f deploy/local/docker-compose.yml config --no-interpolate --format json | ci-check-compose.py

Fails on the high-severity patterns that Trivy flags in Dockerfiles and Kubernetes, plus AGENTS.md Section 9.2:
privileged containers, added capabilities, host namespaces, the Docker socket, unconfined security profiles, a
latest or missing image tag, a published port that is not bound to loopback (only the gateway publishes any), and
a literal secret in `environment`.
"""
import json
import re
import sys

compose = json.load(sys.stdin)
problems = []


def fail(service, rule, text):
    problems.append(f"{service}: {rule}: {text}")


for name, svc in compose.get("services", {}).items():
    if svc.get("privileged"):
        fail(name, "COMPOSE-001 CRITICAL", "privileged: true")
    for cap in svc.get("cap_add") or []:
        fail(name, "COMPOSE-002 HIGH", f"cap_add {cap}")
    for key in ("network_mode", "pid", "ipc", "userns_mode", "uts"):
        if svc.get(key) == "host":
            fail(name, "COMPOSE-003 HIGH", f"{key}: host")
    for option in svc.get("security_opt") or []:
        if "unconfined" in option:
            fail(name, "COMPOSE-004 HIGH", f"security_opt {option}")
    for volume in svc.get("volumes") or []:
        source = volume.get("source", "") if isinstance(volume, dict) else str(volume).split(":")[0]
        if source.rstrip("/").endswith("docker.sock") or source in ("/", "/etc", "/proc", "/sys"):
            fail(name, "COMPOSE-005 CRITICAL", f"mounts {source}")
    image = svc.get("image", "")
    # The postgres image is pinned once, in deploy/base-images/Dockerfile; scripts/ci-check-base-images.py checks that
    # Compose takes it from POSTGRES_IMAGE (no default) and that the pin has a tag and a digest.
    if re.fullmatch(r"\$\{POSTGRES_IMAGE:\?[^}]+\}", image):
        image = ""
    if image and not re.search(r"[:@]", image.rsplit("/", 1)[-1]) or image.endswith(":latest"):
        fail(name, "COMPOSE-006 HIGH", f"image '{image}' has no tag or uses latest")
    for port in svc.get("ports") or []:
        host_ip = port.get("host_ip", "") if isinstance(port, dict) else ""
        if host_ip not in ("127.0.0.1", "::1"):
            fail(name, "COMPOSE-007 HIGH", f"port {port.get('published', port) if isinstance(port, dict) else port} is not bound to loopback")
    env = svc.get("environment") or {}
    for key, value in env.items():
        # A secret must come from the environment file: a ${...} reference, never a literal.
        if re.search(r"(PASSWORD|SECRET|PRIVATE_KEY|TOKEN)$", key) and value and not str(value).startswith("${"):
            fail(name, "COMPOSE-008 HIGH", f"{key} holds a literal value")

for problem in problems:
    print(f"::error file=deploy/local/docker-compose.yml::{problem}")
print(f"Compose check: {len(compose.get('services', {}))} services, {len(problems)} problem(s)")
sys.exit(1 if problems else 0)
