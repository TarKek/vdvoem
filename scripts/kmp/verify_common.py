#!/usr/bin/env python3
"""Small, dependency-free KMP migration audit.

This is intentionally a source audit rather than a build replacement.  It is
safe to run on Windows, Linux, and CI without Gradle, a JDK, Android SDK, or
Postgres.  A failed check is reported as ``fail``; a check that cannot be
performed is reported as ``blocked`` and makes the process fail as well.
"""

from __future__ import annotations

import argparse
import json
import re
import sqlite3
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable


ROOT = Path(__file__).resolve().parents[2]
BASELINE_PATH = Path(__file__).with_name("migration-baseline.json")
COMMON_ROOTS = (ROOT / "core", ROOT / "feature", ROOT / "composeApp")
PLATFORM_SOURCE_PARTS = {"androidMain", "iosMain", "jvmMain", "nativeMain"}
FORBIDDEN_IMPORT = re.compile(
    r"^\s*import\s+(?:android(?:\.|$)|java(?:\.|$)|javax(?:\.|$)|platform(?:\.|$))"
)
PROJECT_DEPENDENCY = re.compile(
    r"(?:implementation|api|compileOnly|runtimeOnly|testImplementation)\s*\(\s*project\(\s*\":([^)]+)\s*\"\s*\)"
)

# These are the business tables from the Room database at the migration
# boundary.  The list is deliberately explicit: adding a table must be a
# reviewed compatibility decision, not an accidental migration side effect.
ROOM_TABLES = {
    "pair",
    "events",
    "wishes",
    "gifts",
    "pokes",
    "quiz_scores",
    "lessons",
    "tasks",
    "cycle_days",
    "cycle_settings",
    "cycle_periods",
    "cycle_forecast_settings",
    "diary_entries",
    "diary_reminders",
    "partner_preferences",
    "pair_entries",
}
LEGACY_ROOM_VERSION = 13
ROOM_VERSION = 18
ROOM_NAME = "vdvoem.db"


@dataclass
class Check:
    name: str
    status: str
    details: Any


def source_files() -> Iterable[Path]:
    for base in COMMON_ROOTS:
        if not base.exists():
            continue
        yield from (p for p in base.rglob("*.kt") if p.is_file())


def is_common(path: Path) -> bool:
    return "src" in path.parts and "commonMain" in path.parts


def check_platform_imports() -> Check:
    violations: list[dict[str, Any]] = []
    scanned = 0
    for path in source_files():
        if not is_common(path):
            continue
        scanned += 1
        # A native ``platform.*`` import in a platform source set is valid;
        # in commonMain it is always a portability leak and is not exempted.
        for line_no, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if FORBIDDEN_IMPORT.match(line):
                violations.append({"file": str(path.relative_to(ROOT)), "line": line_no, "text": line.strip()})
    return Check(
        "common_platform_imports",
        "pass" if not violations else "fail",
        {"scanned_files": scanned, "violations": violations},
    )


def check_architecture_dependencies() -> Check:
    violations: list[dict[str, Any]] = []
    scanned = 0
    # Core common code cannot depend on feature/module code.  Feature modules
    # may depend on core, but must not depend on another feature module.
    for path in ROOT.rglob("build.gradle.kts"):
        rel = path.relative_to(ROOT)
        if any(part in {"build", ".gradle"} for part in rel.parts):
            continue
        parts = rel.parts
        owner = parts[0:2] if len(parts) > 1 and parts[0] in {"core", "feature", "module"} else parts[:1]
        owner_kind = owner[0] if owner else "root"
        if owner_kind not in {"core", "feature", "module"}:
            continue
        scanned += 1
        text = path.read_text(encoding="utf-8")
        for dependency in PROJECT_DEPENDENCY.findall(text):
            target_parts = dependency.split(":")
            target_kind = target_parts[0]
            invalid = (owner_kind == "core" and target_kind in {"feature", "module"}) or (
                owner_kind == "feature" and target_kind == "feature" and target_parts != list(owner)
            )
            if invalid:
                violations.append(
                    {
                        "file": str(rel),
                        "dependency": dependency,
                        "reason": "core-to-feature/module or feature-to-feature dependency",
                    }
                )
    return Check(
        "common_architecture_dependencies",
        "pass" if not violations else "fail",
        {"scanned_build_files": scanned, "violations": violations},
    )


def check_copied_screens() -> Check:
    """Reject legacy copies of migrated sources even if the two versions have drifted."""
    duplicates: list[dict[str, str]] = []
    common_root = ROOT / "composeApp/src/commonMain/kotlin"
    legacy_root = ROOT / "app/src/main/java"
    if not common_root.exists() or not legacy_root.exists():
        return Check("copied_screen_implementations", "blocked", {"error": "common or legacy app source root is missing"})
    modules = [ROOT / "composeApp", *ROOT.glob("core/*"), *ROOT.glob("feature/*")]
    for module in modules:
        android = legacy_root if module == ROOT / "composeApp" else module / "src/main/java"
        for legacy in android.rglob("*.kt"):
            common = module / "src/commonMain/kotlin" / legacy.relative_to(android)
            if not common.is_file():
                continue
            duplicates.append({"common": str(common.relative_to(ROOT)), "legacy": str(legacy.relative_to(ROOT))})
    return Check(
        "copied_screen_implementations",
        "pass" if not duplicates else "fail",
        {"duplicates": duplicates},
    )


def _resource_keys(path: Path) -> tuple[set[str], list[str]]:
    root = ET.parse(path).getroot()
    keys: set[str] = set()
    malformed: list[str] = []
    for element in root:
        if element.tag not in {"string", "plurals", "string-array", "array"}:
            continue
        name = element.attrib.get("name")
        if not name:
            malformed.append(f"{element.tag} without name")
        else:
            keys.add(name)
    return keys, malformed


def check_resource_formatting(*, source_only: bool = False) -> Check:
    """Validate string escaping shared by Compose Resources and Android AAPT."""
    # StringResourcesUtils.kt only replaces %(\d+)\$[ds]. The XML converter's
    # handleSpecialCharacters resolves \uXXXX and does not treat formatted as
    # an instruction to disable Compose's numbered argument substitution.
    argument = re.compile(r"%(?:(\d+)\$)?[ds]")
    quote_escape = re.compile(r"\\['\"]")
    percent_literal = re.compile(r"%\d+\$[ds]%")
    violations: list[dict[str, Any]] = []
    scanned_files = 0
    scanned_values = 0
    publication_files_checked = 0
    publication_root = ROOT / "build/publication/vdvoem-kmp"
    for base in (*COMMON_ROOTS, ROOT / "module"):
        for path in sorted(base.glob("**/src/commonMain/composeResources/values*/*.xml")):
            scanned_files += 1
            relative = str(path.relative_to(ROOT))
            if not source_only and publication_root.is_dir():
                published = publication_root / path.relative_to(ROOT)
                publication_files_checked += 1
                if not published.is_file():
                    violations.append(
                        {"file": relative, "error": "missing corresponding publication resource"}
                    )
                elif path.read_bytes() != published.read_bytes():
                    violations.append(
                        {"file": relative, "error": "publication resource differs from commonMain source"}
                    )
            try:
                resources = ET.parse(path).getroot()
            except (ET.ParseError, OSError) as error:
                violations.append({"file": relative, "error": str(error)})
                continue
            for element in resources:
                if element.tag not in {"string", "plurals", "string-array"}:
                    continue
                values = [element] if element.tag == "string" else list(element)
                for index, value in enumerate(values):
                    scanned_values += 1
                    text = "".join(value.itertext())
                    resource = f"{element.tag}:{element.get('name', '<unnamed>')}"
                    if value is not element:
                        resource += f"[{value.get('quantity', str(index))}]"
                    invalid = [
                        match.group()
                        for match in argument.finditer(text)
                        if match.group(1) is None or int(match.group(1)) < 1
                    ]
                    problems = []
                    if invalid:
                        problems.append(f"use numbered %1$d/%1$s arguments instead of {invalid}")
                    if "'" in text:
                        problems.append("write apostrophes as \\u0027 for Compose/AAPT compatibility")
                    if quote_escape.search(text):
                        problems.append("Compose keeps backslash quote escapes literal; use \\u0027 for apostrophes")
                    if percent_literal.search(text) and element.get("formatted") != "false":
                        problems.append('set formatted="false" when a numbered substitution is followed by a literal percent sign')
                    if "%%" in text:
                        problems.append("Compose keeps %% literal; use a single % for a percent sign")
                    if problems:
                        violations.append({"file": relative, "resource": resource, "problems": problems})
    status = "fail" if violations else "pass" if scanned_files else "blocked"
    return Check(
        "common_resource_formatting",
        status,
        {
            "scanned_files": scanned_files,
            "scanned_values": scanned_values,
            "publication_files_checked": publication_files_checked,
            "violations": violations,
        },
    )


def check_resource_parity() -> Check:
    pairs: list[dict[str, Any]] = []
    problems: list[dict[str, Any]] = []
    for ru in ROOT.glob("**/src/commonMain/composeResources/values/strings.xml"):
        en = ru.parent.parent / "values-en" / "strings.xml"
        record: dict[str, Any] = {"ru": str(ru.relative_to(ROOT)), "en": str(en.relative_to(ROOT))}
        if not en.exists():
            record["status"] = "blocked"
            record["missing"] = "values-en/strings.xml"
            problems.append(record)
            pairs.append(record)
            continue
        try:
            ru_keys, ru_bad = _resource_keys(ru)
            en_keys, en_bad = _resource_keys(en)
        except (ET.ParseError, OSError) as error:
            record["status"] = "blocked"
            record["error"] = str(error)
            problems.append(record)
            pairs.append(record)
            continue
        missing_in_en = sorted(ru_keys - en_keys)
        missing_in_ru = sorted(en_keys - ru_keys)
        record.update({"status": "pass", "ru": len(ru_keys), "en": len(en_keys)})
        if missing_in_en or missing_in_ru or ru_bad or en_bad:
            record["status"] = "fail"
            record.update(
                {
                    "missing_in_en": missing_in_en,
                    "missing_in_ru": missing_in_ru,
                    "malformed_ru": ru_bad,
                    "malformed_en": en_bad,
                }
            )
            problems.append(record)
        # Compare with the frozen pre-migration contract. HEAD contains only
        # migrated paths after commit and a shallow CI checkout has no history.
        relative = ru.relative_to(ROOT)
        module = relative.parts[0]
        legacy_module = "app" if module == "composeApp" else "/".join(relative.parts[:2]) if module == "feature" else module
        legacy_path = f"{legacy_module}/src/main/res/values/strings.xml"
        try:
            baseline_resources = _load_baseline()["resources"]
            legacy_keys = set(baseline_resources.get(legacy_path, []))
            missing_legacy = sorted(legacy_keys - ru_keys)
            record["legacy_keys"] = len(legacy_keys)
            if missing_legacy:
                record["status"] = "fail"
                record["missing_from_common_vs_legacy"] = missing_legacy
                problems.append(record)
        except (RuntimeError, KeyError) as error:
            record["status"] = "blocked"
            record["error"] = str(error)
            problems.append(record)
        pairs.append(record)
    status = "pass" if pairs and not problems else "fail" if problems else "blocked"
    return Check("common_resource_string_parity", status, {"pairs": pairs, "problems": problems})


def _load_baseline() -> dict[str, Any]:
    try:
        return json.loads(BASELINE_PATH.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise RuntimeError(f"cannot read migration baseline: {error}") from error


def _find_database_source() -> tuple[Path, str]:
    candidates = [
        ROOT / "core/data/src/commonMain/kotlin/app/vdvoem/core/data/db/VdvoemDatabase.kt",
        ROOT / "core/data/src/main/java/app/vdvoem/core/data/db/VdvoemDatabase.kt",
    ]
    for candidate in candidates:
        if candidate.exists():
            return candidate, candidate.read_text(encoding="utf-8")
    raise RuntimeError("VdvoemDatabase.kt is not present in commonMain or the legacy source set")


def _extract_migration_sql(source: str) -> list[tuple[int, int, list[str]]]:
    # We execute the actual SQL strings from the migrated database source, not
    # a second hand-written schema copy.  A tiny brace/string scanner is used
    # instead of trying to parse Kotlin.
    migrations: list[tuple[int, int, list[str]]] = []
    header = re.compile(r"MIGRATION_(\d+)_(\d+)\s*=\s*object\s*:\s*Migration\(\d+,\s*\d+\)")
    for match in header.finditer(source):
        start = source.find("override fun migrate", match.end())
        if start < 0:
            continue
        body_start = source.find("{", start)
        if body_start < 0:
            continue
        depth = 0
        in_triple = False
        end = len(source)
        i = body_start
        while i < len(source):
            if source.startswith('"""', i):
                in_triple = not in_triple
                i += 3
                continue
            if not in_triple:
                if source[i] == "{":
                    depth += 1
                elif source[i] == "}":
                    depth -= 1
                    if depth == 0:
                        end = i
                        break
            i += 1
        body = source[body_start:end]
        statements: list[str] = []
        for triple in re.findall(r'"""(.*?)"""\.trimIndent\(\)', body, re.S):
            statements.append(triple.strip())
        for quoted in re.findall(r'db\.execSQL\(\s*"((?:\\.|[^"\\])*)"\s*\)', body):
            statements.append(bytes(quoted, "utf-8").decode("unicode_escape"))
        migrations.append((int(match.group(1)), int(match.group(2)), statements))
    return sorted(migrations)


def _base_v1_schema() -> str:
    # v1 is the only schema that predates a migration.  It is reconstructed
    # from the original committed entity source, and only has the two tables
    # that existed at that version.
    return """
    CREATE TABLE `pair` (
      `id` TEXT NOT NULL, `pairId` TEXT NOT NULL, `nameA` TEXT NOT NULL,
      `nameB` TEXT NOT NULL, `sinceMillis` INTEGER NOT NULL,
      `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER,
      PRIMARY KEY(`id`)
    );
    CREATE TABLE `events` (
      `id` TEXT NOT NULL, `pairId` TEXT NOT NULL, `title` TEXT NOT NULL,
      `dateMillis` INTEGER NOT NULL, `annual` INTEGER NOT NULL,
      `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER,
      PRIMARY KEY(`id`)
    );
    PRAGMA user_version = 1;
    """


def _table_columns(connection: sqlite3.Connection) -> dict[str, list[str]]:
    tables = [row[0] for row in connection.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")]
    return {table: [row[1] for row in connection.execute(f'PRAGMA table_info("{table}")')] for table in tables}


def check_database_contract() -> Check:
    try:
        path, source = _find_database_source()
        migrations = _extract_migration_sql(source)
        baseline = _load_baseline()["database"]
        original_tables = set(baseline["tables"])
        if baseline["version"] != LEGACY_ROOM_VERSION or baseline["name"] != ROOM_NAME or not original_tables <= ROOM_TABLES:
            return Check("database_migration_contract", "fail", {"baseline": baseline, "expected_version": ROOM_VERSION, "expected_name": ROOM_NAME, "expected_tables": sorted(ROOM_TABLES)})
        declared_version = re.search(r"\bversion\s*=\s*(\d+)", source)
        if declared_version is None or int(declared_version.group(1)) != ROOM_VERSION:
            return Check("database_migration_contract", "fail", {"declared_version": declared_version.group(1) if declared_version else None, "expected_version": ROOM_VERSION})
        if [(a, b) for a, b, _ in migrations] != [(i, i + 1) for i in range(1, ROOM_VERSION)]:
            return Check(
                "database_migration_contract",
                "fail",
                {"source": str(path.relative_to(ROOT)), "baseline": baseline, "migrations": [(a, b) for a, b, _ in migrations], "expected_version": ROOM_VERSION},
            )
        connection = sqlite3.connect(":memory:")
        connection.executescript(_base_v1_schema())
        connection.execute("INSERT INTO pair VALUES ('pair-1','pair-1','A','B',1700000000000,1700000000000,NULL)")
        connection.execute("INSERT INTO events VALUES ('event-1','pair-1','event',1700000000000,0,1700000000001,1700000000000)")
        connection.commit()
        for from_version, to_version, statements in migrations:
            for statement in statements:
                # The date conversion contains Kotlin interpolation and is
                # intentionally executed as a semantic SQLite equivalent.
                statement = re.sub(r"\$\{utcMidnight\(\"([^\"]+)\"\)\}", r"(CAST(strftime('%s', `\1` / 1000, 'unixepoch', 'localtime', 'start of day') AS INTEGER) * 1000)", statement)
                connection.executescript(statement)
            connection.execute(f"PRAGMA user_version = {to_version}")
        tables = _table_columns(connection)
        preserved = {
            "pair_name": ROOM_NAME,
            "version": connection.execute("PRAGMA user_version").fetchone()[0],
            "tables": sorted(tables),
            "pair_row": connection.execute("SELECT id, nameA, nameB, deletedAt FROM pair").fetchone(),
            "event_row": connection.execute("SELECT id, title, deletedAt FROM events").fetchone(),
            "preference_owner_index": [
                (row[1], row[2]) for row in connection.execute("PRAGMA index_list(partner_preferences)")
                if row[1] == "index_partner_preferences_pairId_ownerDeviceId"
            ],
        }
        expected_columns = {
            "pair_entries": {"id", "kind", "payload", "pairId", "ownerDeviceId", "parentId", "shared", "version", "updatedAt", "deletedAt", "pending", "attached"},
            "wishes": {"experience", "steps"},
            "pair": {"id", "pairId", "nameA", "nameB", "sinceMillis", "birthdayA", "birthdayB", "updatedAt", "deletedAt"},
            "events": {"id", "pairId", "title", "dateMillis", "annual", "updatedAt", "deletedAt"},
            "partner_preferences": {
                "id", "pairId", "ownerDeviceId", "sizes", "treats", "flowers", "fragrances",
                "avoid", "note", "updatedAt", "deletedAt", "version", "shoeSize",
                "dislikedTreats", "dislikedFlowers", "dislikedFragrances",
            },
        }
        column_errors = {table: sorted(expected - set(tables.get(table, []))) for table, expected in expected_columns.items() if not expected <= set(tables.get(table, []))}
        errors = []
        if preserved["version"] != ROOM_VERSION:
            errors.append(f"version={preserved['version']}, expected {ROOM_VERSION}")
        if set(tables) != ROOM_TABLES:
            errors.append(f"tables={sorted(tables)}, expected {sorted(ROOM_TABLES)}")
        if column_errors:
            errors.append(f"missing columns: {column_errors}")
        if preserved["preference_owner_index"] != [("index_partner_preferences_pairId_ownerDeviceId", 1)]:
            errors.append(f"missing unique preference owner index: {preserved['preference_owner_index']}")
        if preserved["pair_row"] != ("pair-1", "A", "B", None) or preserved["event_row"] != ("event-1", "event", 1700000000000):
            errors.append(f"seed rows changed: {preserved['pair_row']}, {preserved['event_row']}")
        connection.close()
        return Check("database_migration_contract", "pass" if not errors else "fail", {"source": str(path.relative_to(ROOT)), "baseline": baseline, "errors": errors, "observed": preserved, "migrations": len(migrations)})
    except (OSError, RuntimeError, sqlite3.Error, UnicodeError) as error:
        return Check("database_migration_contract", "blocked", {"error": str(error)})


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--report", type=Path, help="write the JSON report to this path")
    parser.add_argument("--source-only", action="store_true", help="audit sources independently of a previous publication snapshot")
    args = parser.parse_args()
    checks = [check_platform_imports(), check_architecture_dependencies(), check_copied_screens(), check_resource_parity(), check_resource_formatting(source_only=args.source_only), check_database_contract()]
    report = {
        "tool": "scripts/kmp/verify_common.py",
        "root": str(ROOT),
        "checks": [{"name": check.name, "status": check.status, "details": check.details} for check in checks],
        "status": "pass" if all(check.status == "pass" for check in checks) else "fail",
    }
    rendered = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(rendered, encoding="utf-8")
    print(rendered, end="")
    return 0 if report["status"] == "pass" else 1


if __name__ == "__main__":
    sys.exit(main())
