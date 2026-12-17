"""Fasst build/reports/pitest/mutations.xml als Markdown-Tabelle zusammen: Mutationswert je Klasse, schwächste zuerst."""
import collections
import pathlib
import sys
import xml.etree.ElementTree as ET

REPORT = pathlib.Path("build/reports/pitest/mutations.xml")
# Diese Ausgänge zählt PIT als bemerkt.
DETECTED = {"KILLED", "TIMED_OUT", "MEMORY_ERROR", "RUN_ERROR"}
WORST = 25


def main() -> int:
    if not REPORT.is_file():
        print("No mutation report was written.")
        return 0
    totals = collections.Counter()
    found = collections.Counter()
    survivors = 0
    uncovered = 0
    for mutation in ET.parse(REPORT).getroot().iter("mutation"):
        name = mutation.findtext("mutatedClass", "?").split("$")[0]
        status = mutation.get("status")
        totals[name] += 1
        if status in DETECTED:
            found[name] += 1
        elif status == "NO_COVERAGE":
            uncovered += 1
        else:
            survivors += 1
    overall = sum(totals.values())
    if overall == 0:
        print("No mutants in this package.")
        return 0
    detected = sum(found.values())
    print(f"**{detected / overall:.1%}** of {overall} mutants detected, {survivors} survived, {uncovered} without a test.\n")
    print("| Class | Detected | Mutants |")
    print("|---|---:|---:|")
    for name in sorted(totals, key=lambda n: (found[n] / totals[n], -totals[n]))[:WORST]:
        print(f"| {name.removeprefix('de.lembergmax.gitmax.')} | {found[name] / totals[name]:.0%} | {totals[name]} |")
    return 0


sys.exit(main())
