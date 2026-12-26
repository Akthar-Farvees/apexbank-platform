#!/usr/bin/env python3
"""Prints a Markdown summary of test results and line coverage, for $GITHUB_STEP_SUMMARY.

Usage: python3 scripts/ci-summary.py   (after ./mvnw verify; reads */target of every module)
Only reports. It always exits 0: Maven decides whether the build passes.
"""
import csv
import xml.etree.ElementTree as ElementTree
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODULES = [ROOT / "common", ROOT / "metrics", *sorted(p.parent for p in ROOT.glob("services/*/pom.xml"))]


def read_tests(directory):
    """Returns (run, failed, skipped, failed test names), or None if there are no reports."""
    reports = sorted(directory.glob("TEST-*.xml"))
    if not reports:
        return None
    run = failed = skipped = 0
    names = []
    for report in reports:
        try:
            suite = ElementTree.parse(report).getroot()
        except ElementTree.ParseError:
            failed += 1
            names.append(f"{report.name} (unreadable report)")
            continue
        run += int(suite.get("tests", 0))
        failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
        skipped += int(suite.get("skipped", 0))
        for case in suite.iter("testcase"):
            if case.find("failure") is not None or case.find("error") is not None:
                names.append(f"{case.get('classname')}.{case.get('name')}")
    return run, failed, skipped, names


def read_coverage(report):
    """Returns (covered lines, all lines), or None if there is no report."""
    if not report.is_file():
        return None
    with report.open(newline="") as handle:
        rows = list(csv.DictReader(handle))
    covered = sum(int(row["LINE_COVERED"]) for row in rows)
    return covered, covered + sum(int(row["LINE_MISSED"]) for row in rows)


def percent(coverage):
    if coverage is None or coverage[1] == 0:
        return "no report"
    return f"{100 * coverage[0] / coverage[1]:.1f}% ({coverage[0]}/{coverage[1]})"


def main():
    print("## Tests and coverage\n")
    print("| Module | Unit tests | Integration tests | Failed | Skipped | Line coverage |")
    print("|---|---:|---:|---:|---:|---:|")
    totals = [0, 0, 0, 0]
    lines = [0, 0]
    failures = []
    for module in MODULES:
        unit = read_tests(module / "target" / "surefire-reports")
        integration = read_tests(module / "target" / "failsafe-reports")
        coverage = read_coverage(module / "target" / "site" / "jacoco" / "jacoco.csv")
        results = [r for r in (unit, integration) if r]
        counts = [
            unit[0] if unit else 0,
            integration[0] if integration else 0,
            sum(r[1] for r in results),
            sum(r[2] for r in results),
        ]
        totals = [total + count for total, count in zip(totals, counts)]
        failures += [name for r in results for name in r[3]]
        if coverage:
            lines = [lines[0] + coverage[0], lines[1] + coverage[1]]
        cells = [counts[0] if unit else "-", counts[1] if integration else "-",
                 counts[2] if results else "-", counts[3] if results else "-"]
        print(f"| {module.name} | " + " | ".join(map(str, cells)) + f" | {percent(coverage)} |")
    print("| **Total** | " + " | ".join(map(str, totals)) + f" | {percent(tuple(lines))} |")
    print("\n`-` or `no report` means the build did not get that far, or the module has no such tests.")
    if failures:
        print("\n### Failed tests\n")
        for name in failures[:20]:
            print(f"- `{name}`")
        if len(failures) > 20:
            print(f"- and {len(failures) - 20} more: see the test-reports artifact")


if __name__ == "__main__":
    main()
