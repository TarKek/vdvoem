-- Frozen from scripts/kmp/verify_common.py::_base_v1_schema(), not from KMP Room.
-- Cross-checked against b9ac5c816dbc997bbab72e88835a06a30fc1cebe (version = 1).
-- One complete statement per line; see README.md for provenance and limitations.
CREATE TABLE `pair` (`id` TEXT NOT NULL, `pairId` TEXT NOT NULL, `nameA` TEXT NOT NULL, `nameB` TEXT NOT NULL, `sinceMillis` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`));
CREATE TABLE `events` (`id` TEXT NOT NULL, `pairId` TEXT NOT NULL, `title` TEXT NOT NULL, `dateMillis` INTEGER NOT NULL, `annual` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`));
PRAGMA user_version = 1;
