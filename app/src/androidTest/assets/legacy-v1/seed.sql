-- The original audit's pair/event values, with canonical synthetic UUIDs.
-- Keep the deleted event: a migration must retain its payload and tombstone.
INSERT INTO `pair` (`id`, `pairId`, `nameA`, `nameB`, `sinceMillis`, `updatedAt`, `deletedAt`) VALUES ('00000000-0000-4000-8000-000000000001', '00000000-0000-4000-8000-000000000001', 'A', 'B', 1700000000000, 1700000000000, NULL);
INSERT INTO `events` (`id`, `pairId`, `title`, `dateMillis`, `annual`, `updatedAt`, `deletedAt`) VALUES ('00000000-0000-4000-8000-000000000010', '00000000-0000-4000-8000-000000000001', 'event', 1700000000000, 0, 1700000000001, 1700000000000);
-- A live annual event also checks DAO filtering, UTF-8, SQL quoting and a different date.
INSERT INTO `events` (`id`, `pairId`, `title`, `dateMillis`, `annual`, `updatedAt`, `deletedAt`) VALUES ('00000000-0000-4000-8000-000000000011', '00000000-0000-4000-8000-000000000001', 'Встреча; O''Reilly ♥', 1609461000123, 1, 1700000000002, NULL);
