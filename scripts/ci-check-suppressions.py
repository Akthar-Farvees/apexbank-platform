#!/usr/bin/env python3
"""Fails unless every Dependency-Check suppression has a justification and an expiry date."""
import re
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1] if len(sys.argv) > 1 else "dependency-check-suppressions.xml"
namespace = "{https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.4.xsd}"
problems = []
for number, entry in enumerate(ET.parse(path).getroot(), start=1):
    if not (entry.findtext(namespace + "notes") or "").strip():
        problems.append(f"suppression {number} has no <notes> justification")
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}Z?", entry.get("until", "")):
        problems.append(f"suppression {number} has no until=\"yyyy-mm-dd\" expiry date")
for problem in problems:
    print(f"::error file={path}::{problem}")
sys.exit(1 if problems else 0)
