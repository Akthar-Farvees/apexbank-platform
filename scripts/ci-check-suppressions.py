#!/usr/bin/env python3
"""Fails unless every suppression has a justification and an expiry date that has not passed.

  ci-check-suppressions.py [dependency-check-suppressions.xml]   Dependency-Check XML (default)
  ci-check-suppressions.py .trivyignore                          Trivy ignore file

.trivyignore format: one entry per line, `<id> exp:yyyy-mm-dd` (Trivy itself stops ignoring the id after that
date), with a justification in the comment lines directly above it. Blank lines separate entries. Example:

    # CVE-2026-0001 is in a test-only tool that the image does not run. Fixed upstream in 1.2.4, due 2027-01.
    CVE-2026-0001 exp:2027-02-01
"""
import datetime
import re
import sys
import xml.etree.ElementTree as ET

DATE = re.compile(r"\d{4}-\d{2}-\d{2}")
today = datetime.datetime.now(datetime.timezone.utc).date()


def valid_date(text):
    """Returns the date, or None for text that is not a real yyyy-mm-dd date."""
    if not DATE.fullmatch(text):
        return None
    try:
        return datetime.date.fromisoformat(text)
    except ValueError:
        return None


def check_dependency_check(path):
    namespace = "{https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.4.xsd}"
    problems = []
    for number, entry in enumerate(ET.parse(path).getroot(), start=1):
        if not (entry.findtext(namespace + "notes") or "").strip():
            problems.append(f"suppression {number} has no <notes> justification")
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}Z?", entry.get("until", "")):
            problems.append(f"suppression {number} has no until=\"yyyy-mm-dd\" expiry date")
    return problems


def check_trivyignore(path):
    problems = []
    comment = []  # justification lines directly above the entry
    with open(path, encoding="utf-8") as handle:
        for number, raw in enumerate(handle, start=1):
            line = raw.strip()
            if not line:
                comment = []
            elif line.startswith("#"):
                comment.append(line.lstrip("#").strip())
            else:
                where = f"line {number}"
                fields = line.split()
                expiry = [f for f in fields[1:] if f.startswith("exp:")]
                if len(fields) != 2 or len(expiry) != 1:
                    problems.append(f"{where}: write `<id> exp:yyyy-mm-dd` and nothing else on the line")
                else:
                    date = valid_date(expiry[0][4:])
                    if date is None:
                        problems.append(f"{where}: `{expiry[0]}` is not a date, use exp:yyyy-mm-dd")
                    elif date < today:
                        problems.append(f"{where}: {fields[0]} expired on {date}, fix it or renew it with a reason")
                    elif (date - today).days > 90:
                        problems.append(f"{where}: {fields[0]} expires on {date}, more than 90 days away")
                if len(" ".join(comment)) < 20:
                    problems.append(f"{where}: {fields[0]} needs a justification in the comment lines above it")
                comment = []
    return problems


path = sys.argv[1] if len(sys.argv) > 1 else "dependency-check-suppressions.xml"
problems = check_trivyignore(path) if path.endswith(".trivyignore") else check_dependency_check(path)
for problem in problems:
    print(f"::error file={path}::{problem}")
sys.exit(1 if problems else 0)
