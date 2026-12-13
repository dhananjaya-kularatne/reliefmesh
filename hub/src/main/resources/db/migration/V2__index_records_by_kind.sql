-- Pulls for some kinds only read "kind IN (...) AND position > N"; this index finds them directly.
CREATE INDEX records_kind_position ON records (kind, position);
