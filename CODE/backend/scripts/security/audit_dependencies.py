# AC-06 (T9.3): Audit only public Maven coordinates; fail explicitly on findings or an incomplete scan.
"""python scripts/security/audit_dependencies.py --manifest build/reports/security/dependencies.txt --output build/reports/security/osv.json"""
import argparse
import datetime
import json
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path


def request_json(url, body=None):
    data = None if body is None else json.dumps(body).encode("utf-8")
    request = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json", "User-Agent": "FoodRescue-dependency-audit"})
    with urllib.request.urlopen(request, timeout=45) as response:
        return json.load(response)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    report = {
        "scannedAt": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "source": "https://api.osv.dev/v1/querybatch",
        "scope": "Resolved Maven production runtime libraries and packaged Swagger UI assets; excludes OS/container/JDK/build plugins/test-only libraries",
        "complete": False,
        "packages": [],
    }
    code = 2
    try:
        coordinates = sorted(set(line.strip() for line in args.manifest.read_text(encoding="utf-8").splitlines() if line.strip()))
        if not coordinates or any(not re.fullmatch(r"[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+\-]+", line) for line in coordinates):
            raise ValueError("Dependency manifest is empty or malformed")
        packages = [dict(zip(("group", "artifact", "version"), coordinate.split(":"))) for coordinate in coordinates]
        report["packageCount"] = len(packages)
        for offset in range(0, len(packages), 100):
            chunk = packages[offset:offset + 100]
            queries = [{"package": {"ecosystem": "Maven", "name": p["group"] + ":" + p["artifact"]}, "version": p["version"]} for p in chunk]
            result = request_json(report["source"], {"queries": queries})["results"]
            if len(result) != len(chunk):
                raise ValueError("OSV returned an incomplete batch")
            for package, entry in zip(chunk, result):
                if "error" in entry:
                    raise ValueError("OSV package query failed")
                report["packages"].append({"name": package["group"] + ":" + package["artifact"], "version": package["version"], "vulns": entry.get("vulns", [])})
        ids = sorted({v["id"] for p in report["packages"] for v in p["vulns"]})
        report["advisories"] = []
        for identifier in ids:
            advisory = request_json("https://api.osv.dev/v1/vulns/" + identifier)
            report["advisories"].append({"id": identifier, "aliases": advisory.get("aliases", []), "summary": advisory.get("summary"), "severity": advisory.get("severity", []), "url": "https://osv.dev/vulnerability/" + identifier})
        report["complete"] = True
        report["advisoryCount"] = len(ids)
        code = 1 if ids else 0
        print(f"OSV: {len(packages)} package versions, {len(ids)} advisory IDs, complete=True")
    except (OSError, ValueError, KeyError, TypeError, urllib.error.URLError) as error:
        # Do not report an unavailable vulnerability service as a clean result.
        report["error"] = type(error).__name__
        print(f"OSV scan incomplete: {type(error).__name__}", file=sys.stderr)
    finally:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        temporary = args.output.with_suffix(args.output.suffix + ".tmp")
        temporary.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        temporary.replace(args.output)
    return code


if __name__ == "__main__":
    sys.exit(main())
