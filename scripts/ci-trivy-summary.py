#!/usr/bin/env python3
"""Markdown job summary for one image: vulnerability findings from Trivy's SARIF and the SBOM size.

  ci-trivy-summary.py <service> <image> <trivy.sarif> <sbom.cdx.json>
"""
import json
import os
import re
import sys
from collections import Counter

service, image, sarif_path, sbom_path = sys.argv[1:5]


def load(path):
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


print(f"### Image scan: {service}\n")
print(f"`{image}`\n")
sarif = load(sarif_path)
if sarif is None:
    print("No scan report: the scan did not finish.\n")
else:
    findings = []
    for run in sarif.get("runs", []):
        for result in run.get("results", []):
            text = result.get("message", {}).get("text", "")
            field = lambda name: (re.search(rf"{name}: (.*)", text) or [None, "?"])[1].strip()
            findings.append((field("Severity"), result.get("ruleId", "?"), field("Package"),
                             field("Installed Version"), field("Fixed Version")))
    counts = Counter(f[0] for f in findings)
    print(f"CRITICAL: {counts['CRITICAL']}, HIGH: {counts['HIGH']} (fixable only, `.trivyignore` applied)\n")
    if findings:
        print("| Severity | Id | Package | Installed | Fixed in |\n|---|---|---|---|---|")
        for finding in sorted(findings)[:50]:
            print("| " + " | ".join(finding) + " |")
        print()
sbom = load(sbom_path)
if sbom is None or sbom.get("bomFormat") != "CycloneDX":
    print("SBOM: missing or not CycloneDX.")
    sys.exit(1)
print(f"SBOM: CycloneDX {sbom.get('specVersion')}, {len(sbom.get('components', []))} components (artifact `sbom-{service}`).")
