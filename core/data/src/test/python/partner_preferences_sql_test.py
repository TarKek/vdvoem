"""Production Room v1->v19 migration, preference DAO SQL and file persistence."""

from pathlib import Path
import importlib.util
import json
import re
import sqlite3
import sys
import tempfile
import unittest


DATA = Path(__file__).resolve().parents[2]
ROOT = DATA.parents[2]
DATABASE = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/VdvoemDatabase.kt"
DAO = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/PartnerPreferencesDao.kt"
SHARED_DAO = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/Daos.kt"
FACTORY = DATA / "commonMain/kotlin/app/vdvoem/core/data/db/DatabaseFactory.kt"
SCHEMAS = ROOT / "core/data/schemas/app.vdvoem.core.data.db.VdvoemDatabase"
FIXTURES = ROOT / "app/src/androidTest/assets/legacy-v13"
AUDIT_PATH = ROOT / "scripts/kmp/verify_common.py"
DISLIKED_COLUMNS = ("dislikedTreats", "dislikedFlowers", "dislikedFragrances")

# Reuse the source audit's brace/string scanner, so the test executes production
# migration statements rather than a second manually maintained DDL.
spec = importlib.util.spec_from_file_location("preference_migration_audit", AUDIT_PATH)
audit = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = audit
spec.loader.exec_module(audit)


def queries(source):
    return {
        name: "".join(json.loads('"' + part + '"') for part in re.findall(r'"((?:\\.|[^"\\])*)"', expression))
        for expression, name in re.findall(
            r"@Query\((.*?)\)\s*(?:suspend\s+)?fun\s+(\w+)\(",
            source.read_text(encoding="utf-8"), re.S,
        )
    }


class PartnerPreferencesSqlTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="preferences-", dir=DATA)
        self.path = Path(self.directory.name) / "preferences.db"
        self.connection = sqlite3.connect(self.path)
        for name in ("schema.sql", "seed.sql"):
            for line in (FIXTURES / name).read_text(encoding="utf-8").splitlines():
                statement = line.strip()
                if statement and not statement.startswith("--"):
                    self.connection.execute(statement)
        self.connection.execute("PRAGMA user_version = 13")
        self.connection.commit()
        self.migrations = audit._extract_migration_sql(DATABASE.read_text(encoding="utf-8"))
        self.sql = queries(DAO)

    def tearDown(self):
        self.connection.close()
        self.directory.cleanup()

    def migrate(self, start, end):
        for before, after, statements in self.migrations:
            if start <= before and after <= end:
                for statement in statements:
                    self.connection.execute(statement)
                self.connection.execute(f"PRAGMA user_version = {after}")

    def snapshot(self, excluding=()):
        names = self.connection.execute(
            "SELECT name FROM sqlite_master WHERE type='table' "
            "AND name NOT IN ('room_master_table', 'android_metadata') ORDER BY name"
        ).fetchall()
        return {
            name: self.connection.execute(f'SELECT * FROM "{name}" ORDER BY id').fetchall()
            for (name,) in names if name not in excluding
        }

    def test_v18_preserves_wishes_and_reopens_with_empty_extensions(self):
        self.migrate(13, 17)
        self.insert()
        expected = self.snapshot()
        self.assertTrue(expected['wishes'])
        expected['wishes'] = [row + ('', '[]') for row in expected['wishes']]
        expected['pair_entries'] = []
        self.migrate(17, 18)
        self.connection.commit()
        self.connection.close()
        self.connection = sqlite3.connect(self.path)
        self.assertEqual(expected, self.snapshot())
        self.assertEqual(('ok',), self.connection.execute('pragma integrity_check').fetchone())

    def insert(self, record_id="own", pair_id="pair-a", owner_id="owner", **fields):
        values = dict(
            id=record_id, pairId=pair_id, ownerDeviceId=owner_id,
            sizes="M / 38", treats="Шоколад\nБез орехов", flowers="Пионы 🌸",
            fragrances="Цитрус", avoid="Лилии", note="  Пробелы\n",
            updatedAt=1234, deletedAt=None, version=2,
        ) | fields
        self.connection.execute(
            "INSERT INTO partner_preferences (" + ",".join(values) + ") VALUES (" +
            ",".join("?" for _ in values) + ")", tuple(values.values()),
        )

    def reopen(self):
        self.connection.commit()
        self.connection.close()
        self.connection = sqlite3.connect(self.path)

    def test_migration_14_15_is_additive_and_preserves_all_legacy_rows(self):
        self.migrate(13, 14)
        self.connection.execute(
            "INSERT INTO cycle_periods VALUES ('period', 'pair-a', 100, NULL, 1234, NULL)"
        )
        self.connection.execute(
            "INSERT INTO cycle_forecast_settings VALUES ('forecast', 'pair-a', 28, 5, 2345, NULL)"
        )
        before = self.snapshot()

        self.migrate(14, 15)
        self.reopen()

        self.assertEqual(before, self.snapshot(excluding={"partner_preferences"}))
        self.assertEqual(15, self.connection.execute("PRAGMA user_version").fetchone()[0])
        self.assertEqual("ok", self.connection.execute("PRAGMA integrity_check").fetchone()[0])
        self.assertEqual([], self.connection.execute("SELECT * FROM partner_preferences").fetchall())

    def test_migration_15_through_16_to_17_preserves_free_text_tombstones_and_all_other_rows(self):
        self.migrate(13, 15)
        self.insert(sizes="  M / 38 (EU)\nОбувь 39½ — O'Reilly 👟  ")
        self.insert("empty", pair_id="pair-b", sizes="")
        self.insert("partner", owner_id="partner", sizes="Ж" * 4000, deletedAt=999, version=7)
        self.reopen()
        expected = self.snapshot()
        expected["partner_preferences"] = [row + ("", "", "", "") for row in expected["partner_preferences"]]

        self.migrate(15, 17)
        self.reopen()

        self.assertEqual(17, self.connection.execute("PRAGMA user_version").fetchone()[0])
        self.assertEqual("ok", self.connection.execute("PRAGMA integrity_check").fetchone()[0])
        self.assertEqual(expected, self.snapshot())
        info = self.connection.execute("PRAGMA table_info(partner_preferences)").fetchall()
        self.assertEqual(("shoeSize", "TEXT", 1, "''", 0), info[-4][1:])

    def test_populated_v16_adds_only_empty_dislikes_and_preserves_all_values_on_reopen(self):
        self.migrate(13, 16)
        self.insert(shoeSize="  EU 39½ 👟  ", treats="  Шоколад; O'Reilly\n🍫  ", avoid="  Лилии\nБез орехов  ")
        self.insert("empty", pair_id="pair-b", sizes="", treats="", flowers="", fragrances="", avoid="", note="")
        self.insert("deleted", owner_id="partner", shoeSize="43 EU", fragrances="Я" * 4000, deletedAt=999, version=7)
        self.reopen()
        expected = self.snapshot()
        expected["partner_preferences"] = [row + ("", "", "") for row in expected["partner_preferences"]]

        self.migrate(16, 17)
        self.reopen()

        self.assertEqual(17, self.connection.execute("PRAGMA user_version").fetchone()[0])
        self.assertEqual("ok", self.connection.execute("PRAGMA integrity_check").fetchone()[0])
        self.assertEqual(expected, self.snapshot())
        info = self.connection.execute("PRAGMA table_info(partner_preferences)").fetchall()
        self.assertEqual([(name, "TEXT", 1, "''", 0) for name in DISLIKED_COLUMNS], [row[1:] for row in info[-3:]])

    def test_v19_does_not_replace_legacy_preferences(self):
        self.migrate(13, 18)
        self.connection.execute("INSERT INTO partner_preferences(id,pairId,ownerDeviceId,note,updatedAt,version) VALUES('card','p','a','чай',42,3)")
        self.migrate(18, 19)
        self.assertEqual(('чай', 42, 3, '{}'), self.connection.execute(
            'SELECT note,updatedAt,version,extra FROM partner_preferences').fetchone())

    def test_complete_chain_is_registered_and_executable(self):
        self.assertEqual([(i, i + 1) for i in range(1, 19)], [(a, b) for a, b, _ in self.migrations])
        registered = re.findall(r"VdvoemDatabase\.MIGRATION_(\d+)_(\d+)", FACTORY.read_text(encoding="utf-8"))
        self.assertEqual([(str(a), str(b)) for a, b, _ in self.migrations], registered)
        contract = audit.check_database_contract()
        self.assertEqual("pass", contract.status, contract.details)

    def test_v15_matches_exported_schema_columns_defaults_and_unique_index(self):
        self.migrate(13, 15)
        info = self.connection.execute("PRAGMA table_info(partner_preferences)").fetchall()
        by_name = {row[1]: row for row in info}
        self.assertEqual(
            ["id", "pairId", "ownerDeviceId", "sizes", "treats", "flowers", "fragrances", "avoid", "note", "updatedAt", "deletedAt", "version"],
            list(by_name),
        )
        for name in ("sizes", "treats", "flowers", "fragrances", "avoid", "note"):
            self.assertEqual(("TEXT", 1, "''"), by_name[name][2:5])
        self.assertEqual(("INTEGER", 1, "1"), by_name["version"][2:5])
        self.assertEqual(1, by_name["id"][5])
        self.assertEqual(0, by_name["deletedAt"][3])
        indexes = self.connection.execute("PRAGMA index_list(partner_preferences)").fetchall()
        index = next(row for row in indexes if row[1] == "index_partner_preferences_pairId_ownerDeviceId")
        self.assertEqual(1, index[2])
        self.assertEqual(
            ["pairId", "ownerDeviceId"],
            [row[2] for row in self.connection.execute(f'PRAGMA index_info("{index[1]}")')],
        )
        schema = json.loads((SCHEMAS / "15.json").read_text(encoding="utf-8"))["database"]
        entity = next(entity for entity in schema["entities"] if entity["tableName"] == "partner_preferences")
        self.assertEqual(15, schema["version"])
        previous = json.loads((SCHEMAS / "14.json").read_text(encoding="utf-8"))["database"]
        by_table = {item["tableName"]: item for item in schema["entities"]}
        self.assertEqual(len(previous["entities"]) + 1, len(schema["entities"]))
        for old in previous["entities"]:
            current = by_table[old["tableName"]]
            for key in ("createSql", "fields", "primaryKey"):
                self.assertEqual(old[key], current[key], (old["tableName"], key))
            self.assertEqual(old.get("indices", []), current.get("indices", []))
        self.assert_exported_preferences(entity, info, indexes)

    def test_v16_export_only_appends_shoe_size_and_matches_migrated_table(self):
        self.assert_export_appends_columns(16, ("shoeSize",))

    def test_v17_export_only_appends_dislikes_and_matches_migrated_table(self):
        self.assert_export_appends_columns(17, DISLIKED_COLUMNS)

    def assert_export_appends_columns(self, version, columns):
        self.migrate(13, version)
        schema = json.loads((SCHEMAS / f"{version}.json").read_text(encoding="utf-8"))["database"]
        previous = json.loads((SCHEMAS / f"{version - 1}.json").read_text(encoding="utf-8"))["database"]
        self.assertEqual(version, schema["version"])
        self.assertNotEqual(previous["identityHash"], schema["identityHash"])
        current = {item["tableName"]: item for item in schema["entities"]}
        old = {item["tableName"]: item for item in previous["entities"]}
        entity = current.pop("partner_preferences")
        original = old.pop("partner_preferences")
        self.assertEqual(old, current)
        self.assertEqual(original["primaryKey"], entity["primaryKey"])
        self.assertEqual(original["indices"], entity["indices"])
        self.assertEqual(original["fields"], entity["fields"][:-len(columns)])
        self.assertEqual(columns, tuple(field["columnName"] for field in entity["fields"][-len(columns):]))
        info = self.connection.execute("PRAGMA table_info(partner_preferences)").fetchall()
        indexes = self.connection.execute("PRAGMA index_list(partner_preferences)").fetchall()
        self.assert_exported_preferences(entity, info, indexes)

    def assert_exported_preferences(self, entity, info, indexes):
        exported = sqlite3.connect(":memory:")
        try:
            exported.execute(entity["createSql"].replace("${TABLE_NAME}", "partner_preferences"))
            for index in entity["indices"]:
                exported.execute(index["createSql"].replace("${TABLE_NAME}", "partner_preferences"))
            self.assertEqual(info, exported.execute("PRAGMA table_info(partner_preferences)").fetchall())
            self.assertEqual(indexes, exported.execute("PRAGMA index_list(partner_preferences)").fetchall())
        finally:
            exported.close()

    def test_unique_owner_slot_includes_tombstones_and_leaves_other_pairs_and_owners(self):
        self.migrate(13, 17)
        self.insert(deletedAt=2000)
        with self.assertRaises(sqlite3.IntegrityError):
            self.insert("duplicate")
        self.insert("partner", owner_id="partner")
        self.insert("other-pair", pair_id="pair-b")
        self.assertEqual(3, self.connection.execute("SELECT COUNT(*) FROM partner_preferences").fetchone()[0])

    def test_fields_nulls_tombstones_and_version_survive_reopening(self):
        self.migrate(13, 17)
        self.insert(shoeSize="  EU 39½  ", dislikedTreats=" Изюм\nХалва ", dislikedFlowers="Розы 🌹", dislikedFragrances="Мускус")
        self.insert("partner", owner_id="partner", sizes="", flowers="", note="", deletedAt=999, version=7)
        before = self.connection.execute(self.sql["allPreferencesIncludingDeleted"]).fetchall()

        self.reopen()

        self.assertEqual(before, self.connection.execute(self.sql["allPreferencesIncludingDeleted"]).fetchall())
        self.assertEqual(2, len(before))
        self.assertEqual(
            ("M / 38", "Шоколад\nБез орехов", "Пионы 🌸", "Цитрус", "Лилии", "  Пробелы\n", 1234, None, 2,
             "  EU 39½  ", " Изюм\nХалва ", "Розы 🌹", "Мускус"),
            self.connection.execute(self.sql["preferenceById"], {"id": "own"}).fetchone()[3:],
        )
        self.assertEqual(
            "partner", self.connection.execute(
                self.sql["preferenceForOwner"], {"pairId": "pair-a", "ownerDeviceId": "partner"}
            ).fetchone()[0],
        )

    def test_delete_foreign_cache_preserves_only_own_cards_across_reopening(self):
        self.migrate(13, 17)
        self.insert()
        self.insert("own-old", pair_id="pair-b", deletedAt=100)
        self.insert("partner", owner_id="partner")
        self.insert("former-partner", pair_id="pair-b", owner_id="former", deletedAt=100)

        self.connection.execute(self.sql["deleteForeignPreferences"], {"ownerDeviceId": "owner"})
        self.reopen()

        self.assertEqual({"own", "own-old"}, {row[0] for row in self.connection.execute(self.sql["allPreferencesIncludingDeleted"])})

    def test_scoped_cleanup_keeps_active_partner_and_exact_own_uuid(self):
        self.migrate(13, 17)
        self.insert()
        self.insert("own-old", pair_id="pair-b")
        self.insert("partner", owner_id="partner")
        self.insert("former-partner", pair_id="pair-b", owner_id="former")

        self.connection.execute(
            self.sql["deleteForeignPreferencesOutsidePair"], {"ownerDeviceId": "owner", "pairId": "pair-a"}
        )
        self.connection.execute(
            self.sql["deleteOwnPreferencesExcept"], {"ownerDeviceId": "owner", "id": "own"}
        )
        self.reopen()

        self.assertEqual({"own", "partner"}, {row[0] for row in self.connection.execute(self.sql["allPreferencesIncludingDeleted"])})
        self.connection.execute(self.sql["deletePreference"], {"id": "partner"})
        self.assertEqual(["own"], [row[0] for row in self.connection.execute(self.sql["allPreferencesIncludingDeleted"])])

    def test_common_pair_promotion_cannot_reassign_preference_rows(self):
        self.migrate(13, 17)
        self.insert()
        self.insert("partner", owner_id="partner")
        before = self.connection.execute(self.sql["allPreferencesIncludingDeleted"]).fetchall()
        shared = queries(SHARED_DAO)
        for name, statement in shared.items():
            if name.startswith("reassign"):
                self.connection.execute(statement, {"sourceId": "pair-a", "targetId": "pair-b"})

        self.assertEqual(before, self.connection.execute(self.sql["allPreferencesIncludingDeleted"]).fetchall())
        self.assertNotIn("partner_preferences", SHARED_DAO.read_text(encoding="utf-8"))

    def test_failed_move_restores_old_slot_when_transaction_rolls_back(self):
        self.migrate(13, 17)
        self.insert()
        self.insert("partner", owner_id="partner")
        self.connection.commit()
        before = self.connection.execute(self.sql["allPreferencesIncludingDeleted"]).fetchall()

        with self.assertRaises(sqlite3.IntegrityError):
            with self.connection:
                self.connection.execute(self.sql["deletePreference"], {"id": "own"})
                self.insert("partner", pair_id="new-pair", owner_id="owner")

        self.reopen()
        self.assertEqual(before, self.connection.execute(self.sql["allPreferencesIncludingDeleted"]).fetchall())


if __name__ == "__main__":
    unittest.main()
