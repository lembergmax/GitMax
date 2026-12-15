"""Schreibt die Abdeckung je Paket aus dem JaCoCo-Bericht als Markdown-Tabelle (für die Zusammenfassung eines CI-Laufs)."""
import sys
import xml.etree.ElementTree as ET

REPORT = "build/reports/jacoco/jacocoUnitTestReport/jacocoUnitTestReport.xml"
PREFIX = "de/lembergmax/gitmax/"


def counters(element):
    return {c.get("type"): (int(c.get("missed")), int(c.get("covered"))) for c in element.findall("counter")}


def percent(values, kind):
    missed, covered = values.get(kind, (0, 0))
    total = missed + covered
    return "-" if total == 0 else f"{100 * covered / total:.1f} %"


def main():
    try:
        root = ET.parse(REPORT).getroot()
    except (OSError, ET.ParseError):
        print("### Coverage\n\nNo JaCoCo report was written (the tests did not run to the end).")
        return 0
    print("### Coverage (JVM unit tests)\n")
    print("| Package | Lines | Branches | Missed lines |")
    print("|---|---:|---:|---:|")
    for package in sorted(root.findall("package"), key=lambda p: p.get("name")):
        values = counters(package)
        name = package.get("name").replace(PREFIX, "") or "(root)"
        print(f"| `{name}` | {percent(values, 'LINE')} | {percent(values, 'BRANCH')} | {values.get('LINE', (0, 0))[0]} |")
    total = counters(root)
    print(f"| **Total** | **{percent(total, 'LINE')}** | **{percent(total, 'BRANCH')}** | **{total.get('LINE', (0, 0))[0]}** |")
    return 0


if __name__ == "__main__":
    sys.exit(main())
