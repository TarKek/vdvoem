#!/usr/bin/env python3
"""Capture the pre-KMP Android contract at an explicitly selected Git commit."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ref", help="pre-migration Git commit; never the migrated HEAD")
    args = parser.parse_args()
    commit = subprocess.check_output(["git", "rev-parse", args.ref], cwd=ROOT, text=True).strip()

    def source(path):
        data = subprocess.check_output(["git", "show", f"{commit}:{path}"], cwd=ROOT)
        hashes[path] = hashlib.sha256(data).hexdigest()
        return data.decode("utf-8")

    hashes = {}
    database = source("core/data/src/main/java/app/vdvoem/core/data/db/VdvoemDatabase.kt")
    entities = source("core/data/src/main/java/app/vdvoem/core/data/db/Entities.kt")
    paths = subprocess.check_output(["git", "ls-tree", "-r", "--name-only", commit], cwd=ROOT, text=True).splitlines()
    resources = {}
    for path in paths:
        if path.endswith("/src/main/res/values/strings.xml") and path.startswith(("app/", "feature/")):
            xml = ET.fromstring(source(path))
            resources[path] = sorted(element.attrib["name"] for element in xml if "name" in element.attrib)
    baseline = {
        "source_commit": commit,
        "sha256": hashes,
        "database": {
            "version": int(re.search(r"version\s*=\s*(\d+)", database).group(1)),
            "name": re.search(r'const\s+val\s+NAME\s*=\s*"([^"]+)"', database).group(1),
            "tables": sorted(set(re.findall(r'@Entity\(tableName\s*=\s*"([^"]+)"', entities))),
        },
        "resources": resources,
    }
    output = Path(__file__).with_name("migration-baseline.json")
    output.write_text(json.dumps(baseline, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Captured baseline from {commit}: {len(resources)} resource sets")


if __name__ == "__main__":
    main()
