-- How far this hub has pulled from each neighbour hub, so a restart carries on from there.
CREATE TABLE peer_cursors (
    peer     TEXT PRIMARY KEY,
    position BIGINT NOT NULL CHECK (position >= 0)
);
