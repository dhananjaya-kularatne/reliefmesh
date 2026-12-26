-- When each record last changed here, in epoch milliseconds. Existing records count from now.
ALTER TABLE records ADD COLUMN changed_at bigint NOT NULL
    DEFAULT (extract(epoch FROM now()) * 1000)::bigint;
ALTER TABLE records ALTER COLUMN changed_at DROP DEFAULT;

-- The newest tombstone removed from the record, if any. Old writes to fields it lacks are ignored.
ALTER TABLE records
    ADD COLUMN removed_wall_time bigint,
    ADD COLUMN removed_logical   integer,
    ADD COLUMN removed_replica   text,
    ADD CONSTRAINT records_removed_complete CHECK (
        (removed_wall_time IS NULL) = (removed_logical IS NULL)
        AND (removed_logical IS NULL) = (removed_replica IS NULL));

-- Finds the records that still have tombstones without reading every field.
CREATE INDEX record_fields_cleared ON record_fields (record_id) WHERE value IS NULL;
