-- The hub's merged copy of every relief record.
CREATE TABLE records (
    id       uuid   PRIMARY KEY,
    kind     text   NOT NULL,
    -- When the record last changed, counted in changes stored by this hub. Devices pull
    -- "everything after position N", and the unique index makes that query fast.
    position bigint NOT NULL UNIQUE CHECK (position > 0)
);

-- The fields of each record, one row per field, with the timestamp of the write that set it.
CREATE TABLE record_fields (
    record_id uuid    NOT NULL REFERENCES records (id),
    field     text    NOT NULL,
    -- NULL when the field was cleared. The row stays, with the time of the clear, so that an
    -- older write arriving later cannot bring the value back.
    value     text,
    wall_time bigint  NOT NULL,
    logical   integer NOT NULL,
    replica   text    NOT NULL,
    PRIMARY KEY (record_id, field)
);
