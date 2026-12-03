#!/usr/bin/env python3
"""Query OSV for every resolved Maven coordinate in a Gradle dependency report.

Usage: osv_scan.py <gradle-dependencies.txt> <report.json>
Prints a Markdown summary. Report-only: exit code 0 unless the report could not
be produced (network or parse failure -> 2). Gate policy is documented in docs/CI.md.
"""
import json
import re
import sys
import urllib.request

COORD = re.compile(r"([\w.\-]+):([\w.\-]+):([\w.\-]+)(?: -> ([\w.\-]+))?")


def coordinates(path):
    found = set()
    with open(path) as fh:
        for line in fh:
            m = COORD.search(line)
            if not m:
                continue
            group, artifact, version, resolved = m.groups()
            version = resolved or version
            if version.startswith("{"):
                continue
            found.add((f"{group}:{artifact}", version))
    return sorted(found)


def query(coords):
    results = []
    for i in range(0, len(coords), 500):
        batch = [{"package": {"name": n, "ecosystem": "Maven"}, "version": v} for n, v in coords[i:i + 500]]
        req = urllib.request.Request(
            "https://api.osv.dev/v1/querybatch",
            data=json.dumps({"queries": batch}).encode(),
            headers={"Content-Type": "application/json"},
        )
        with urllib.request.urlopen(req, timeout=60) as resp:
            results += json.load(resp)["results"]
    return results


def main() -> int:
    try:
        coords = coordinates(sys.argv[1])
        if not coords:
            print("no coordinates found in dependency report", file=sys.stderr)
            return 2
        results = query(coords)
    except Exception as exc:  # noqa: BLE001 - report any failure as tool failure
        print(f"OSV scan failed: {exc}", file=sys.stderr)
        return 2
    hits = [
        {"package": n, "version": v, "ids": [x["id"] for x in r.get("vulns", [])]}
        for (n, v), r in zip(coords, results)
        if r.get("vulns")
    ]
    with open(sys.argv[2], "w") as fh:
        json.dump({"coordinates": len(coords), "affected": hits}, fh, indent=2)
    print(f"### Dependency scan (OSV): {len(hits)} of {len(coords)} resolved coordinates have advisories\n")
    if hits:
        print("| Package | Version | Advisories |\n|---|---|---|")
        for h in hits:
            print(f"| `{h['package']}` | {h['version']} | {len(h['ids'])} |")
    return 0


if __name__ == "__main__":
    sys.exit(main())
