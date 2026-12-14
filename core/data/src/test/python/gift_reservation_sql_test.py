import sqlite3
import unittest

from local_pair_sql_test import production_queries


class GiftReservationSqlTest(unittest.TestCase):
    def setUp(self):
        self.sql = production_queries()
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.executescript("""
            CREATE TABLE wishes(id TEXT PRIMARY KEY, pairId TEXT, status TEXT, updatedAt INTEGER, deletedAt INTEGER);
            CREATE TABLE gifts(id TEXT PRIMARY KEY, pairId TEXT, wish_id TEXT, updatedAt INTEGER, deletedAt INTEGER);
            INSERT INTO wishes VALUES ('w','p','RESERVED',200,NULL);
            INSERT INTO gifts VALUES ('a','p','w',100,NULL), ('b','p','w',101,NULL), ('c','other','w',100,NULL);
        """)

    def release(self, timestamp, local):
        self.db.execute(self.sql['releaseReservation'], dict(wishId='w', pairId='p', timestamp=timestamp, local=local))

    def delete(self, gift):
        with self.db:
            if self.db.execute(self.sql['markGiftDeleted'], dict(id=gift, now=50)).rowcount:
                row = self.db.execute(self.sql['giftById'], dict(id=gift)).fetchone()
                self.release(row[3], True)

    def wish(self):
        return self.db.execute('SELECT status, updatedAt FROM wishes').fetchone()

    def test_only_last_live_link_releases_and_versions_advance(self):
        self.delete('a')
        self.assertEqual(('RESERVED', 200), self.wish())
        self.delete('b')
        self.delete('b')
        self.assertEqual(('WANTED', 201), self.wish())
        self.assertEqual((102, 102), self.db.execute("SELECT updatedAt, deletedAt FROM gifts WHERE id='b'").fetchone())

    def test_done_and_deleted_wishes_are_preserved(self):
        for status, deleted in [('DONE', None), ('RESERVED', 100)]:
            self.db.execute('UPDATE wishes SET status=?, deletedAt=?', (status, deleted))
            self.db.execute('UPDATE gifts SET deletedAt=NULL')
            self.delete('a')
            self.delete('b')
            self.assertEqual((status, 200), self.wish())

    def test_remote_tombstone_respects_newer_reservation(self):
        self.db.execute('UPDATE gifts SET deletedAt=100')
        self.release(150, False)
        self.assertEqual(('RESERVED', 200), self.wish())
        self.release(250, False)
        self.assertEqual(('WANTED', 250), self.wish())
