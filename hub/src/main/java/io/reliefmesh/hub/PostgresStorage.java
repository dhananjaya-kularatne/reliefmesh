package io.reliefmesh.hub;

import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.map.LwwMap;
import io.reliefmesh.crdt.register.LwwRegister;
import io.reliefmesh.hub.core.Storage;
import io.reliefmesh.hub.core.StoredRecord;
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
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link Storage} in PostgreSQL, for the hub service in production.
 *
 * <p>Each record is a row in {@code records} with its kind and position, plus one row per
 * field in {@code record_fields} with the value and the timestamp of the write that set it.
 * Merging happens in Java, with {@link ReliefRecord#merge}, so there is exactly one
 * implementation of the merge rules; the database only stores the result.
 *
 * <p>{@link #merge} runs in one transaction, so a batch is stored completely or not at all,
 * even if the database fails halfway. Errors are never caught here: they reach the hub, which
 * then does not confirm the push.
 */
public final class PostgresStorage implements Storage {

    private static final String SELECT_RECORDS = """
            SELECT r.id, r.kind, r.position, f.field, f.value, f.wall_time, f.logical, f.replica
            FROM %s r
            LEFT JOIN record_fields f ON f.record_id = r.id
            ORDER BY r.position, f.field""";

    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    public PostgresStorage(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager, "transactionManager"));
    }

    @Override
    public void merge(List<ReliefRecord> changes) {
        List<ReliefRecord> checked = List.copyOf(Objects.requireNonNull(changes, "changes"));
        transactions.executeWithoutResult(status -> mergeInTransaction(checked));
    }

    private void mergeInTransaction(List<ReliefRecord> changes) {
        Map<RecordId, ReliefRecord> stored = new HashMap<>();
        Map<RecordId, ReliefRecord> merged = new LinkedHashMap<>();
        for (ReliefRecord change : changes) {
            RecordId id = change.id();
            if (merged.containsKey(id)) {
                merged.put(id, merged.get(id).merge(change));
            } else {
                Optional<ReliefRecord> current = get(id);
                current.ifPresent(record -> stored.put(id, record));
                merged.put(id, current.map(record -> record.merge(change)).orElse(change));
            }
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
                        INSERT INTO records (id, kind, position) VALUES (:id, :kind, :position)
                        ON CONFLICT (id) DO UPDATE SET position = excluded.position""")
                .param("id", id)
                .param("kind", record.kind().name())
                .param("position", position)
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
    public List<StoredRecord> changedAfter(long position, int limit) {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        List<Row> rows = jdbc.sql(SELECT_RECORDS.formatted(
                        "(SELECT * FROM records WHERE position > :position ORDER BY position LIMIT :limit)"))
                .param("position", position)
                .param("limit", limit)
                .query(PostgresStorage::row)
                .list();
        return assemble(rows);
    }

    @Override
    public long lastPosition() {
        return jdbc.sql("SELECT coalesce(max(position), 0) FROM records").query(Long.class).single();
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
