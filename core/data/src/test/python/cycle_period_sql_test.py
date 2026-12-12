"""Host SQLite persistence of the production v13->v14 DDL and period DAO SQL."""

from pathlib import Path
import json
import re
import sqlite3
import tempfile
import unittest


DATA = Path(__file__).resolve().parents[2]
ROOT = DATA.parents[2]
DATABASE = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/VdvoemDatabase.kt"
PERIOD_DAO = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/CyclePeriodDao.kt"
SHARED_DAO = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/Daos.kt"
FORECAST_DAO = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/CycleForecastSettingsDao.kt"
FIXTURES = ROOT / "app/src/androidTest/assets/legacy-v13"


def production_queries(source):
    return {
        name: "".join(json.loads('"' + part + '"') for part in re.findall(r'"((?:\\.|[^"\\])*)"', expression))
        for expression, name in re.findall(
            r"@Query\((.*?)\)\s*(?:suspend\s+)?fun\s+(\w+)\(",
            source.read_text(encoding="utf-8"), re.S,
        )
    }


def migrate_13_14(connection):
    migration = re.search(
        r"val MIGRATION_13_14 = object : Migration\(13, 14\) \{(.*?)\n        }",
        DATABASE.read_text(encoding="utf-8"), re.S,
    )
    if migration is None:
        raise AssertionError("Production MIGRATION_13_14 is missing")
    statements = re.findall(
        r'db\.execSQL\(\s*(?:"""(.*?)"""\.trimIndent\(\)|"((?:\\.|[^"\\])*)")\s*\)',
        migration[1], re.S,
    )
    if len(statements) != 4:
        raise AssertionError("Expected two additive tables and their indexes")
    for multiline, singleline in statements:
        connection.execute(multiline or json.loads('"' + singleline + '"'))
    connection.execute("PRAGMA user_version = 14")


class CyclePeriodSqlTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="cycle-period-", dir=DATA)
        self.path = Path(self.directory.name) / "periods.db"
        self.connection = sqlite3.connect(self.path)
        for name in ("schema.sql", "seed.sql"):
            for line in (FIXTURES / name).read_text(encoding="utf-8").splitlines():
                statement = line.strip()
                if statement and not statement.startswith("--"):
                    self.connection.execute(statement)
        self.connection.execute("PRAGMA user_version = 13")
        self.connection.commit()
        self.queries = (
            production_queries(PERIOD_DAO) | production_queries(SHARED_DAO)
            | production_queries(FORECAST_DAO)
        )

    def tearDown(self):
        self.connection.close()
        self.directory.cleanup()

    def legacy_snapshot(self):
        tables = self.connection.execute(
            "SELECT name FROM sqlite_master WHERE type='table' "
            "AND name NOT IN ('cycle_periods', 'cycle_forecast_settings', 'room_master_table', 'android_metadata') "
            "ORDER BY name"
        ).fetchall()
        return {
            table: self.connection.execute(f'SELECT * FROM "{table}" ORDER BY id').fetchall()
            for (table,) in tables
        }

    def current_pair_id(self):
        return self.connection.execute(self.queries["currentPair"]).fetchone()[0]

    def insert_period(self, record_id, pair_id, start=100, end=None, deleted=None):
        self.connection.execute(
            "INSERT INTO cycle_periods(id,pairId,startEpochDay,endEpochDay,updatedAt,deletedAt) "
            "VALUES(?,?,?,?,?,?)",
            (record_id, pair_id, start, end, 1234, deleted),
        )

    def reopen(self):
        self.connection.commit()
        self.connection.close()
        self.connection = sqlite3.connect(self.path)

    def test_additive_migration_preserves_every_legacy_row_and_reopens(self):
        before = self.legacy_snapshot()
        migrate_13_14(self.connection)
        self.assertEqual(before, self.legacy_snapshot())
        self.assertEqual([], self.connection.execute("SELECT * FROM cycle_periods").fetchall())

        columns = self.connection.execute("PRAGMA table_info(cycle_periods)").fetchall()
        self.assertEqual(
            [("id", "TEXT", 1), ("pairId", "TEXT", 1), ("startEpochDay", "INTEGER", 1),
             ("endEpochDay", "INTEGER", 0), ("updatedAt", "INTEGER", 1), ("deletedAt", "INTEGER", 0)],
            [(row[1], row[2], row[3]) for row in columns],
        )
        self.assertEqual(1, columns[0][5])
        self.assertEqual(
            [(0, 1, "pairId")],
            self.connection.execute("PRAGMA index_info(index_cycle_periods_pairId)").fetchall(),
        )
        pair_id = self.current_pair_id()
        self.insert_period("open", pair_id)
        self.insert_period("deleted", pair_id, 50, 54, deleted=777)
        persisted = self.connection.execute("SELECT * FROM cycle_periods ORDER BY id").fetchall()
        self.reopen()

        self.assertEqual(14, self.connection.execute("PRAGMA user_version").fetchone()[0])
        self.assertEqual(persisted, self.connection.execute("SELECT * FROM cycle_periods ORDER BY id").fetchall())
        self.assertEqual(before, self.legacy_snapshot())

    def test_observation_is_current_pair_scoped_and_keeps_tombstones(self):
        migrate_13_14(self.connection)
        pair_id = self.current_pair_id()
        self.insert_period("active", pair_id, 100, 104)
        self.insert_period("deleted", pair_id, 50, deleted=777)
        self.insert_period("other", "another-pair", 10)

        rows = self.connection.execute(self.queries["observePeriods"]).fetchall()

        self.assertEqual(["deleted", "active"], [row[0] for row in rows])
        self.assertEqual(777, rows[0][5])
        self.assertEqual({pair_id}, {row[1] for row in rows})

    def test_pair_promotion_preserves_uuid_dates_and_tombstone(self):
        migrate_13_14(self.connection)
        source = self.current_pair_id()
        self.insert_period("active", source, 100, 104)
        self.insert_period("deleted", source, 50, deleted=777)
        self.insert_period("unrelated", "another-pair", 10)
        before = self.connection.execute("SELECT * FROM cycle_periods ORDER BY id").fetchall()
        with self.connection:
            self.connection.execute(
                self.queries["reassignCyclePeriods"],
                {"targetId": "server-pair", "sourceId": source},
            )
        self.reopen()
        after = self.connection.execute("SELECT * FROM cycle_periods ORDER BY id").fetchall()

        self.assertEqual(
            [tuple([row[0], "server-pair" if row[1] == source else row[1], *row[2:]]) for row in before],
            after,
        )
        reassignment = re.search(
            r"suspend fun reassignPairRows\([^\n]*\)\s*\{(.*?)\n    }",
            SHARED_DAO.read_text(encoding="utf-8"), re.S,
        )
        self.assertIn("reassignCyclePeriods(sourceId, targetId)", reassignment[1])

    def test_failed_write_transaction_rolls_back_period_and_legacy_days(self):
        migrate_13_14(self.connection)
        self.connection.commit()
        before = self.legacy_snapshot()
        with self.assertRaises(sqlite3.IntegrityError):
            with self.connection:
                self.insert_period("duplicate", self.current_pair_id())
                self.connection.execute("UPDATE cycle_days SET period = 0")
                self.insert_period("duplicate", self.current_pair_id())

        self.assertEqual([], self.connection.execute("SELECT * FROM cycle_periods").fetchall())
        self.assertEqual(before, self.legacy_snapshot())

    def test_zero_forecast_settings_persist_locally_and_follow_pair_promotion(self):
        migrate_13_14(self.connection)
        pair_id = self.current_pair_id()
        shared_before = self.legacy_snapshot()
        self.connection.execute(
            "INSERT INTO cycle_forecast_settings(id,pairId,cycleLength,periodLength,updatedAt,deletedAt) "
            "VALUES(?,?,?,?,?,?)", (pair_id, pair_id, 0, 0, 888, None),
        )
        self.reopen()
        local = self.connection.execute(self.queries["observeForecastSettings"]).fetchone()
        self.assertEqual((pair_id, pair_id, 0, 0, 888, None), local)
        self.assertEqual(shared_before, self.legacy_snapshot())

        self.connection.execute(
            self.queries["reassignCycleForecastSettings"],
            {"sourceId": pair_id, "targetId": "server-pair"},
        )
        self.reopen()
        self.assertEqual(
            (pair_id, "server-pair", 0, 0, 888, None),
            self.connection.execute("SELECT * FROM cycle_forecast_settings").fetchone(),
        )
        self.assertEqual(shared_before, self.legacy_snapshot())


if __name__ == "__main__":
    unittest.main()
