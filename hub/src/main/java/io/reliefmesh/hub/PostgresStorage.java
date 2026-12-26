package io.reliefmesh.hub;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.clock.PhysicalClock;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.hub.core.Source;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.hub.core.StoredRecord;
import io.reliefmesh.hub.core.Tombstones;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.RecordKind;
import io.reliefmesh.model.ReliefRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link Storage} in PostgreSQL. Merging happens in Java, and each batch is stored in one
 * transaction.
 */
public final class PostgresStorage implements Storage {

    private static final String SELECT_RECORDS = """
            SELECT r.id, r.kind, r.position, f.field, f.value, f.wall_time, f.logical, f.replica
            FROM %s r
            LEFT JOIN record_fields f ON f.record_id = r.id
            ORDER BY r.position, f.field""";

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;
    private final PhysicalClock clock;

    /** Uses {@code clock} to note when each record changed. */
    public PostgresStorage(JdbcClient jdbc, PlatformTransactionManager transactionManager, PhysicalClock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager, "transactionManager"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void merge(List<ReliefRecord> changes, Source source) {
        List<ReliefRecord> checked = List.copyOf(Objects.requireNonNull(changes, "changes"));
        Objects.requireNonNull(source, "source");
        transactions.executeWithoutResult(status -> mergeInTransaction(checked, source));
    }

    private void mergeInTransaction(List<ReliefRecord> changes, Source source) {
        Map<RecordId, ReliefRecord> stored = new HashMap<>();
        Map<RecordId, HlcTimestamp> removedUpTo = new HashMap<>();
        Map<RecordId, ReliefRecord> merged = new LinkedHashMap<>();
        for (ReliefRecord change : changes) {
            RecordId id = change.id();
            if (!merged.containsKey(id)) {
                get(id).ifPresent(record -> stored.put(id, record));
                removedUpTo(id).ifPresent(upTo -> removedUpTo.put(id, upTo));
            }
            ReliefRecord current = merged.containsKey(id) ? merged.get(id) : stored.get(id);
            ReliefRecord admitted = Tombstones.admit(change, current, removedUpTo.get(id), source);
            merged.put(id, current == null ? admitted : current.merge(admitted));
        }

        long position = lastPosition();
        for (ReliefRecord record : merged.values()) {
            if (record.equals(stored.get(record.id()))) {
                continue;
            }
            position++;
            write(record, position);
        }
    }

    private void write(ReliefRecord record, long position) {
        UUID id = record.id().value();
        jdbc.sql("""
                        INSERT INTO records (id, kind, position, changed_at)
                        VALUES (:id, :kind, :position, :changedAt)
                        ON CONFLICT (id) DO UPDATE SET
                            position = excluded.position,
                            changed_at = excluded.changed_at""")
                .param("id", id)
                .param("kind", record.kind().name())
                .param("position", position)
                .param("changedAt", clock.currentTimeMillis())
                .update();

        record.fields().fields().forEach((field, register) -> jdbc.sql("""
                        INSERT INTO record_fields (record_id, field, value, wall_time, logical, replica)
                        VALUES (:id, :field, :value, :wallTime, :logical, :replica)
                        ON CONFLICT (record_id, field) DO UPDATE SET
                            value = excluded.value,
                            wall_time = excluded.wall_time,
                            logical = excluded.logical,
                            replica = excluded.replica""")
                .param("id", id)
                .param("field", field)
                .param("value", register.value().orElse(null), Types.VARCHAR)
                .param("wallTime", register.timestamp().wallTime())
                .param("logical", register.timestamp().logical())
                .param("replica", register.timestamp().replica().value())
                .update());
    }

    @Override
    public Optional<ReliefRecord> get(RecordId id) {
        Objects.requireNonNull(id, "id");
        List<Row> rows = jdbc.sql(SELECT_RECORDS.formatted("(SELECT * FROM records WHERE id = :id)"))
                .param("id", id.value())
                .query(PostgresStorage::row)
                .list();
        return assemble(rows).stream().findFirst().map(StoredRecord::record);
    }

    @Override
    public List<StoredRecord> changedAfter(long position, int limit, Set<RecordKind> kinds) {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        if (kinds.isEmpty()) {
            throw new IllegalArgumentException("kinds must not be empty");
        }
        List<Row> rows = jdbc.sql(SELECT_RECORDS.formatted(
                        "(SELECT * FROM records WHERE position > :position AND kind IN (:kinds)"
                                + " ORDER BY position LIMIT :limit)"))
                .param("position", position)
                .param("kinds", kinds.stream().map(RecordKind::name).toList())
                .param("limit", limit)
                .query(PostgresStorage::row)
                .list();
        return assemble(rows);
    }

    @Override
    public long lastPosition() {
        return jdbc.sql("SELECT coalesce(max(position), 0) FROM records").query(Long.class).single();
    }

    @Override
    public int removeTombstones(long position, long changedBefore, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        return transactions.execute(status -> {
            List<Row> rows = jdbc.sql(SELECT_RECORDS.formatted("""
                            (SELECT * FROM records x WHERE position <= :position AND changed_at < :changedBefore
                                AND EXISTS (SELECT 1 FROM record_fields c WHERE c.record_id = x.id AND c.value IS NULL)
                             ORDER BY position LIMIT :limit)"""))
                    .param("position", position)
                    .param("changedBefore", changedBefore)
                    .param("limit", limit)
                    .query(PostgresStorage::row)
                    .list();
            List<StoredRecord> records = assemble(rows);
            for (StoredRecord stored : records) {
                RecordId id = stored.record().id();
                HlcTimestamp newest = Tombstones.newest(stored.record()).orElseThrow();
                HlcTimestamp upTo = removedUpTo(id).filter(old -> old.isAfter(newest)).orElse(newest);
                jdbc.sql("DELETE FROM record_fields WHERE record_id = :id AND value IS NULL")
                        .param("id", id.value())
                        .update();
                jdbc.sql("""
                                UPDATE records SET removed_wall_time = :wallTime, removed_logical = :logical,
                                    removed_replica = :replica
                                WHERE id = :id""")
                        .param("wallTime", upTo.wallTime())
                        .param("logical", upTo.logical())
                        .param("replica", upTo.replica().value())
                        .param("id", id.value())
                        .update();
            }
            return records.size();
        });
    }

    /** Returns the newest tombstone removed from the record, or empty if none was. */
    private Optional<HlcTimestamp> removedUpTo(RecordId id) {
        return jdbc.sql("""
                        SELECT removed_wall_time, removed_logical, removed_replica FROM records
                        WHERE id = :id AND removed_wall_time IS NOT NULL""")
                .param("id", id.value())
                .query((rs, rowNumber) -> new HlcTimestamp(rs.getLong("removed_wall_time"),
                        rs.getInt("removed_logical"), ReplicaId.of(rs.getString("removed_replica"))))
                .optional();
    }

    /** One row of {@link #SELECT_RECORDS}: a record and one of its fields, if it has any. */
    private record Row(UUID id, String kind, long position, String field, String value,
                       long wallTime, int logical, String replica) {
    }

    private static Row row(ResultSet rs, int rowNumber) throws SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getLong("position"),
                rs.getString("field"), rs.getString("value"),
                rs.getLong("wall_time"), rs.getInt("logical"), rs.getString("replica"));
    }

    /** Turns rows, ordered by position, into records, in the same order. */
    private static List<StoredRecord> assemble(List<Row> rows) {
        Map<UUID, List<Row>> byRecord = new LinkedHashMap<>();
        for (Row row : rows) {
            byRecord.computeIfAbsent(row.id(), id -> new ArrayList<>()).add(row);
        }

        List<StoredRecord> records = new ArrayList<>();
        for (List<Row> recordRows : byRecord.values()) {
            Row first = recordRows.getFirst();
            Map<String, LwwRegister<Optional<String>>> fields = new HashMap<>();
            for (Row row : recordRows) {
                if (row.field() != null) {
                    HlcTimestamp timestamp = new HlcTimestamp(row.wallTime(), row.logical(), ReplicaId.of(row.replica()));
                    fields.put(row.field(), LwwRegister.of(Optional.ofNullable(row.value()), timestamp));
                }
            }
            ReliefRecord record = new ReliefRecord(
                    new RecordId(first.id()), RecordKind.valueOf(first.kind()), new LwwMap<>(fields));
            records.add(new StoredRecord(record, first.position()));
        }
        return List.copyOf(records);
    }
}
