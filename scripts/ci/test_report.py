#!/usr/bin/env python3
"""Summarise JUnit XML results: writes Markdown to stdout and JSON to argv[2].

Usage: test_report.py <results-dir> <summary.json>
Exit code 1 if no results were found or any test failed or errored.
"""
import glob
import json
import os
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    results_dir, out_json = sys.argv[1], sys.argv[2]
    files = sorted(glob.glob(os.path.join(results_dir, "**", "TEST-*.xml"), recursive=True))
    suites, total = [], {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    for path in files:
        root = ET.parse(path).getroot()
        row = {k: int(root.get(k, 0)) for k in total}
        row["name"] = root.get("name", os.path.basename(path))
        suites.append(row)
        for k in total:
            total[k] += row[k]
    summary = {"files": len(files), "total": total, "suites": suites}
    with open(out_json, "w") as fh:
        json.dump(summary, fh, indent=2)
    ok = bool(files) and total["failures"] == 0 and total["errors"] == 0
    print(f"### Unit tests: {'PASS' if ok else 'FAIL'}\n")
    print("| Tests | Failures | Errors | Skipped | Suites |\n|---|---|---|---|---|")
    print(f"| {total['tests']} | {total['failures']} | {total['errors']} | {total['skipped']} | {len(files)} |")
    bad = [s for s in suites if s["failures"] or s["errors"]]
    if bad:
        print("\nFailing suites:\n")
        for s in bad:
            print(f"- `{s['name']}`: {s['failures']} failures, {s['errors']} errors")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
