#!/usr/bin/env python3
"""Prints a markdown table (for $GITHUB_STEP_SUMMARY) with tests and coverage of one package.

Sources: JUnit XML (surefire), jacoco.csv, Vitest JSON report and coverage-summary.json.
"""
import argparse
import csv
import glob
import json
import xml.etree.ElementTree as ET


def junit_totals(directory):
    total = failed = 0
    for path in glob.glob(f"{directory}/TEST-*.xml"):
        suite = ET.parse(path).getroot()
        total += int(suite.get("tests", 0))
        failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
    return total, failed


def vitest_totals(path):
    with open(path, encoding="utf-8") as handle:
        report = json.load(handle)
    return report["numTotalTests"], report["numFailedTests"]


def jacoco_pct(path):
    with open(path, encoding="utf-8") as handle:
        rows = list(csv.DictReader(handle))
    pct = {}
    for key, label in (("LINE", "linhas"), ("INSTRUCTION", "instruções"), ("BRANCH", "ramos")):
        covered = sum(int(r[f"{key}_COVERED"]) for r in rows)
        missed = sum(int(r[f"{key}_MISSED"]) for r in rows)
        pct[label] = 100 * covered / (covered + missed) if covered + missed else 100.0
    return pct


def vitest_pct(path):
    with open(path, encoding="utf-8") as handle:
        total = json.load(handle)["total"]
    return {"linhas": total["lines"]["pct"], "instruções": total["statements"]["pct"], "ramos": total["branches"]["pct"]}


def render(name, total, failed, pct):
    cells = " | ".join(f"{pct[k]:.2f}%" for k in ("linhas", "instruções", "ramos"))
    return (
        "| Pacote | Testes | Passaram | Falharam | Linhas | Instruções | Ramos |\n"
        "|---|---|---|---|---|---|---|\n"
        f"| {name} | {total} | {total - failed} | {failed} | {cells} |\n"
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--name", required=True)
    parser.add_argument("--surefire")
    parser.add_argument("--jacoco")
    parser.add_argument("--vitest")
    parser.add_argument("--coverage-summary")
    args = parser.parse_args()
    total, failed = junit_totals(args.surefire) if args.surefire else vitest_totals(args.vitest)
    pct = jacoco_pct(args.jacoco) if args.jacoco else vitest_pct(args.coverage_summary)
    print(render(args.name, total, failed, pct), end="")


if __name__ == "__main__":
    main()
