#!/usr/bin/env python3
"""Prints a Markdown summary of the golden path, for $GITHUB_STEP_SUMMARY.

Usage: python3 scripts/ci-e2e-summary.py   (after scripts/golden-path.sh; reads newman/)
Reads newman/golden-path.txt (Newman's totals), newman/golden-path.xml (JUnit) and newman/ledger.txt (the output
of scripts/check-ledger.sh, which golden-path.sh saves).
Only reports. It always exits 0: golden-path.sh decides whether the job passes.
"""
import re
import xml.etree.ElementTree as ElementTree
from pathlib import Path

NEWMAN = Path(__file__).resolve().parent.parent / "newman"
REPORT = NEWMAN / "golden-path.txt"
JUNIT = NEWMAN / "golden-path.xml"
LEDGER = NEWMAN / "ledger.txt"
MAX_FAILURES = 20
MAX_TEXT = 200


def table_row(text, label):
    """Returns (executed, failed) from a row of Newman's totals table, e.g. 'assertions | 56 | 0'."""
    match = re.search(rf"{label}\s*│\s*(\d+)\s*│\s*(\d+)", text)
    return (int(match.group(1)), int(match.group(2))) if match else None


def failed_assertions():
    """Returns [(request, assertion, message)] from the JUnit report, or None if it is missing or unreadable."""
    if not JUNIT.is_file():
        return None
    try:
        root = ElementTree.parse(JUNIT).getroot()
    except ElementTree.ParseError:
        return None
    failures = []
    for suite in root.iter("testsuite"):
        for case in suite.iter("testcase"):
            problem = case.find("failure")
            if problem is None:
                problem = case.find("error")
            if problem is not None:
                message = (problem.get("message") or problem.text or "").strip().replace("\n", " ")
                failures.append((suite.get("name"), case.get("name"), message[:MAX_TEXT]))
    return failures


def main():
    print("## Golden path\n")
    if not REPORT.is_file():
        print("No Newman report: the stack did not start, or the run stopped before Newman. "
              "See the log of the failed step.")
        return
    text = REPORT.read_text(errors="replace")

    requests = table_row(text, "requests")
    assertions = table_row(text, "assertions")
    duration = re.search(r"total run duration:\s*([^│\n]+?)\s*│", text)
    failures = failed_assertions()

    if requests is None or assertions is None:
        print("Newman did not finish: there is no totals table. See the Newman reports artifact.")
    else:
        print("| | Executed | Failed |")
        print("|---|---:|---:|")
        print(f"| Requests | {requests[0]} | {requests[1]} |")
        print(f"| Assertions | {assertions[0]} | {assertions[1]} |")
        if duration:
            print(f"\nNewman run time: {duration.group(1)}")

    unbalanced = []
    if LEDGER.is_file():
        unbalanced = re.findall(r"^UNBALANCED:\s*(\d+)\s*$", LEDGER.read_text(errors="replace"), re.MULTILINE)
    if unbalanced:
        print(f"\nLedger check: **UNBALANCED: {unbalanced[-1]}**")
    else:
        print("\nLedger check: no result (it runs after Newman, and only if Newman produced a report).")

    if failures:
        print("\n### Failed assertions\n")
        print("| Request | Assertion | Message |")
        print("|---|---|---|")
        for request, assertion, message in failures[:MAX_FAILURES]:
            cells = [text.replace("|", "\\|") for text in (f"`{request}`", f"`{assertion}`", message)]
            print("| " + " | ".join(cells) + " |")
        if len(failures) > MAX_FAILURES:
            print(f"\nand {len(failures) - MAX_FAILURES} more: see the Newman reports artifact")
    elif failures is None:
        print("\nThe JUnit report is missing or unreadable.")


if __name__ == "__main__":
    main()
