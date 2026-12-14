"""Host SQLite regressions using production @Query SQL; no Android runtime required."""

from pathlib import Path
import re
import sqlite3
import unittest

from room_queries import iter_queries, queries


DATA = Path(__file__).resolve().parents[2]
DAO_SOURCE = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/Daos.kt"
ENTITY_SOURCE = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/Entities.kt"
TABLES = (
    "events", "wishes", "gifts", "pokes", "quiz_scores", "lessons", "tasks",
    "cycle_days", "cycle_periods", "cycle_settings", "cycle_forecast_settings", "diary_entries", "diary_reminders",
)


def production_queries():
    return queries(DAO_SOURCE)


def production_schema():
    entities = {}
    for table, body in re.findall(
        r'@Entity\(tableName = "(\w+)"[^\n]*\)\s*data class \w+\((.*?)\n\)',
        ENTITY_SOURCE.read_text(encoding="utf-8"), re.S,
    ):
        columns = []
        for annotation, name, kind, nullable in re.findall(
            r'(?:(@ColumnInfo\([^\n]*\))\s*)?(?:@PrimaryKey\s+)?val (\w+): (\w+)(\?)?', body,
        ):
            alias = re.search(r'name = "(\w+)"', annotation)
            name = alias[1] if alias else name
            sql_type = "INTEGER" if kind in ("Long", "Int", "Boolean") else "REAL" if kind == "Float" else "TEXT"
            columns.append((name, sql_type, bool(nullable)))
        entities[table] = columns
    return entities


class LocalPairSqlTest(unittest.TestCase):
    def setUp(self):
        self.queries = production_queries()
        self.database = sqlite3.connect(":memory:")
        self.schema = production_schema()
        self.assertEqual(set(TABLES) | {"pair"}, set(self.schema))
        for table, columns in self.schema.items():
            definitions = [
                f'"{name}" {kind}' + (" PRIMARY KEY" if name == "id" else "" if nullable else " NOT NULL")
                for name, kind, nullable in columns
            ]
            self.database.execute(f'CREATE TABLE "{table}" ({", ".join(definitions)})')

    def tearDown(self):
        self.database.close()

    def seed(self, table, record_id, pair_id, deleted=False):
        values = {
            name: None if nullable else 17 if kind != "TEXT" else f"value-{name}"
            for name, kind, nullable in self.schema[table]
        }
        values.update(id=record_id, pairId=pair_id, updatedAt=123456, deletedAt=123400 if deleted else None)
        if "version" in values:
            values["version"] = 7
        columns = ", ".join(f'"{name}"' for name in values)
        placeholders = ", ".join("?" for _ in values)
        self.database.execute(f'INSERT INTO "{table}" ({columns}) VALUES ({placeholders})', tuple(values.values()))

    def snapshot(self, table):
        cursor = self.database.execute(f'SELECT * FROM "{table}" ORDER BY id')
        return [dict(zip((column[0] for column in cursor.description), row)) for row in cursor.fetchall()]

    def reassign(self, source, target):
        body = re.search(
            r"suspend fun reassignPairRows\([^\n]*\)\s*\{(.*?)\n    }",
            DAO_SOURCE.read_text(encoding="utf-8"), re.S,
        )
        self.assertIsNotNone(body, "Missing production transaction for atomic pair reassignment")
        calls = re.findall(r"(reassign\w+)\(sourceId, targetId\)", body[1])
        reassignments = [self.queries[name] for name in calls]
        tables = [re.search(r"UPDATE\s+(\w+)", sql, re.I)[1] for sql in reassignments]
        self.assertCountEqual(TABLES, tables, "Every shared table must participate exactly once")
        if source != target:
            for sql in reassignments:
                self.database.execute(sql, {"sourceId": source, "targetId": target})

    def repair(self, target):
        body = re.search(
            r"suspend fun repairLocalPairRows\([^\n]*\)\s*\{(.*?)\n    }",
            DAO_SOURCE.read_text(encoding="utf-8"), re.S,
        )
        self.assertIsNotNone(body, "Missing production sentinel repair transaction")
        sources = re.findall(r'reassignPairRows\("([^"]*)", targetId\)', body[1])
        self.assertCountEqual(("local", ""), sources)
        for source in sources:
            self.reassign(source, target)

    def replace_profile(self, pair_id):
        self.database.execute(self.queries["deleteOtherPairs"], {"id": pair_id})
        self.seed("pair", pair_id, pair_id)
        self.repair(pair_id)

    def test_local_deletion_advances_version_even_when_clock_moves_backwards(self):
        deletes = [q for _, q in iter_queries(DAO_SOURCE) if ' SET deletedAt = ' in q]
        for table in ("events", "lessons", "tasks", "cycle_days", "diary_entries", "diary_reminders", "wishes"):
            with self.subTest(table=table):
                self.seed(table, "record", "pair")
                query = next(q for q in deletes if q.startswith(f'UPDATE {table} '))
                self.database.execute(query, {"id": "record", "now": 123400})
                times = self.database.execute(f'SELECT updatedAt, deletedAt FROM "{table}"').fetchone()
                self.assertEqual((123457, 123457), times)

    def test_existing_profile_recovers_only_exact_sentinels_in_every_table(self):
        self.seed("pair", "pair-A", "pair-A")
        for table in TABLES:
            for index, owner in enumerate(("local", "", "pair-A", "pair-B", " ", "LOCAL")):
                for deleted in (False, True):
                    self.seed(table, f"{index}-{deleted}", owner, deleted)
        before = {table: self.snapshot(table) for table in TABLES}
        self.database.commit()

        with self.database:
            current = self.database.execute(self.queries["currentPair"]).fetchone()[0]
            self.assertEqual("pair-A", current)
            self.repair(current)

        for table in TABLES:
            expected = [dict(row, pairId="pair-A") if row["pairId"] in ("local", "") else row for row in before[table]]
            self.assertEqual(expected, self.snapshot(table), table)

    def test_midway_sql_failure_rolls_back_every_table(self):
        for table in TABLES:
            self.seed(table, "active", "pair-A")
            self.seed(table, "deleted", "pair-A", deleted=True)
        before = {table: self.snapshot(table) for table in TABLES}
        self.database.execute(
            "CREATE TRIGGER reject_pair_change BEFORE UPDATE ON diary_reminders "
            "BEGIN SELECT RAISE(ABORT, 'test failure'); END"
        )
        self.database.commit()

        with self.assertRaises(sqlite3.IntegrityError):
            with self.database:
                self.reassign("pair-A", "pair-B")

        for table in TABLES:
            self.assertEqual(before[table], self.snapshot(table), table)

    def test_profile_replacement_failure_rolls_back_moves_and_keeps_old_profile(self):
        self.seed("pair", "pair-A", "pair-A")
        for table in TABLES:
            self.seed(table, "active", "pair-A")
            self.seed(table, "deleted", "pair-A", deleted=True)
        before = {table: self.snapshot(table) for table in ("pair",) + TABLES}
        self.database.execute(
            "CREATE TRIGGER reject_profile BEFORE INSERT ON pair WHEN NEW.id = 'pair-B' "
            "BEGIN SELECT RAISE(ABORT, 'test profile failure'); END"
        )
        self.database.commit()

        with self.assertRaises(sqlite3.IntegrityError):
            with self.database:
                self.reassign("pair-A", "pair-B")
                self.replace_profile("pair-B")

        for table in ("pair",) + TABLES:
            self.assertEqual(before[table], self.snapshot(table), table)

    def test_promotion_replaces_profile_with_existing_destination_rows_and_sentinels(self):
        self.seed("pair", "pair-A", "pair-A")
        for table in TABLES:
            for owner in ("pair-A", "pair-B", "local", "", "pair-C"):
                self.seed(table, f"row-{owner}", owner, deleted=True)
        before = {table: self.snapshot(table) for table in TABLES}
        self.database.commit()

        with self.database:
            self.reassign("pair-A", "pair-B")
            self.replace_profile("pair-B")

        self.assertEqual(["pair-B"], [row["id"] for row in self.snapshot("pair")])
        for table in TABLES:
            expected = [dict(row, pairId="pair-B") if row["pairId"] in ("pair-A", "local", "") else row for row in before[table]]
            self.assertEqual(expected, self.snapshot(table), table)

    def test_repair_is_atomic_when_second_sentinel_fails(self):
        self.seed("pair", "pair-A", "pair-A")
        for table in TABLES:
            self.seed(table, "local-row", "local")
            self.seed(table, "empty-row", "", deleted=True)
        before = {table: self.snapshot(table) for table in TABLES}
        self.database.execute(
            "CREATE TRIGGER reject_empty BEFORE UPDATE ON diary_reminders WHEN OLD.pairId = '' "
            "BEGIN SELECT RAISE(ABORT, 'test sentinel failure'); END"
        )
        self.database.commit()

        with self.assertRaises(sqlite3.IntegrityError):
            with self.database:
                self.repair("pair-A")

        for table in TABLES:
            self.assertEqual(before[table], self.snapshot(table), table)

    def test_first_write_failure_rolls_back_profile_creation_and_orphan_repair(self):
        for table in TABLES:
            self.seed(table, "legacy-row", "local", deleted=True)
        before = {table: self.snapshot(table) for table in ("pair",) + TABLES}
        self.database.execute(
            "CREATE TRIGGER reject_first_event BEFORE INSERT ON events WHEN NEW.id = 'new-event' "
            "BEGIN SELECT RAISE(ABORT, 'test first write failure'); END"
        )
        self.database.commit()

        with self.assertRaises(sqlite3.IntegrityError):
            with self.database:
                self.replace_profile("new-pair-uuid")
                self.seed("events", "new-event", "new-pair-uuid")

        for table in ("pair",) + TABLES:
            self.assertEqual(before[table], self.snapshot(table), table)

    def test_promote_moves_all_tables_and_tombstones_preserving_payload_and_other_pairs(self):
        for table in TABLES:
            for owner in ("pair-A", "pair-B", "unrelated"):
                for deleted in (False, True):
                    self.seed(table, f"{owner}-{deleted}", owner, deleted)
        before = {table: self.snapshot(table) for table in TABLES}
        self.database.commit()

        with self.database:
            self.reassign("pair-A", "pair-B")

        for table in TABLES:
            expected = [dict(row, pairId="pair-B") if row["pairId"] == "pair-A" else row for row in before[table]]
            self.assertEqual(expected, self.snapshot(table), table)


if __name__ == "__main__":
    unittest.main(verbosity=2)
