package io.reliefmesh.sdk;

import com.google.protobuf.InvalidProtocolBufferException;
import io.reliefmesh.crdt.ReplicaId;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.model.Priority;
import io.reliefmesh.model.RecordId;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.grpc.SyncProtos;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link LocalStore} in a SQLite file. Records are stored as Protobuf, and each change is on disk
 * before it returns.
 */
public final class SqliteLocalStore implements LocalStore {

    /** The version of the tables this code reads and writes. */
    static final int SCHEMA_VERSION = 3;

    private final Connection connection;

    private SqliteLocalStore(Connection connection) {
        this.connection = connection;
    }

    /** Opens the store in {@code file}, creating the file and its tables if needed. */
    public static SqliteLocalStore open(Path file) {
        Objects.requireNonNull(file, "file");
        try {
            Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
            try {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA journal_mode = WAL");
                    statement.execute("PRAGMA synchronous = FULL");
                }
                connection.setAutoCommit(false);
                migrate(connection);
                return new SqliteLocalStore(connection);
            } catch (SQLException | RuntimeException e) {
                connection.close();
                throw e;
            }
        } catch (SQLException e) {
            throw new LocalStoreException("cannot open the store in " + file, e);
        }
    }

    /** Upgrades the tables one version at a time; {@code user_version} holds the version. */
    private static void migrate(Connection connection) throws SQLException {
        int version;
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("PRAGMA user_version")) {
            version = result.getInt(1);
        }
        if (version > SCHEMA_VERSION) {
            throw new LocalStoreException("the store has version " + version
                    + ", but this code only knows version " + SCHEMA_VERSION);
        }
        if (version < 1) {
            createVersion1(connection);
        }
        if (version < 2) {
            migrateToVersion2(connection);
        }
        if (version < 3) {
            migrateToVersion3(connection);
        }
    }

    private static void createVersion1(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE records (id TEXT PRIMARY KEY, data BLOB NOT NULL)");
            // AUTOINCREMENT: a sequence is never given out twice, even after its entry is removed.
            statement.execute("CREATE TABLE outbox (sequence INTEGER PRIMARY KEY AUTOINCREMENT, data BLOB NOT NULL)");
            statement.execute("""
                    CREATE TABLE device_state (
                        id              INTEGER PRIMARY KEY CHECK (id = 1),
                        cursor_hub      TEXT,
                        cursor_position INTEGER,
                        last_wall_time  INTEGER,
                        last_logical    INTEGER,
                        last_replica    TEXT)""");
            statement.execute("INSERT INTO device_state (id) VALUES (1)");
            statement.execute("PRAGMA user_version = 1");
        }
        connection.commit();
    }

    /** Version 2 sends urgent changes first and keeps a cursor per priority. */
    private static void migrateToVersion2(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            // The priority's position in Priority, so ORDER BY priority puts urgent changes first.
            statement.execute("ALTER TABLE outbox ADD COLUMN priority INTEGER NOT NULL DEFAULT 0");
            try (ResultSet result = statement.executeQuery("SELECT sequence, data FROM outbox");
                 PreparedStatement update = connection.prepareStatement(
                         "UPDATE outbox SET priority = ? WHERE sequence = ?")) {
                while (result.next()) {
                    update.setInt(1, rank(decode(result.getBytes(2))));
                    update.setLong(2, result.getLong(1));
                    update.executeUpdate();
                }
            }
            statement.execute("""
                    CREATE TABLE cursors (
                        priority TEXT PRIMARY KEY,
                        hub      TEXT    NOT NULL,
                        position INTEGER NOT NULL)""");
            // The old cursor covered every kind, so each priority can continue from it.
            for (Priority priority : Priority.values()) {
                statement.execute("INSERT INTO cursors (priority, hub, position) SELECT '" + priority.name()
                        + "', cursor_hub, cursor_position FROM device_state WHERE cursor_hub IS NOT NULL");
            }
            statement.execute("ALTER TABLE device_state DROP COLUMN cursor_hub");
            statement.execute("ALTER TABLE device_state DROP COLUMN cursor_position");
            statement.execute("PRAGMA user_version = 2");
        }
        connection.commit();
    }

    /** Version 3 notes when the last finished pull began. Unknown for older stores, so empty. */
    private static void migrateToVersion3(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE device_state ADD COLUMN last_pulled INTEGER");
            statement.execute("PRAGMA user_version = 3");
        }
        connection.commit();
    }

    private static int rank(ReliefRecord change) {
        return change.kind().priority().ordinal();
    }

    @Override
    public void applyLocal(ReliefRecord change) {
        Objects.requireNonNull(change, "change");
        inTransaction(() -> {
            writeRecord(merged(change));
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO outbox (data, priority) VALUES (?, ?)")) {
                insert.setBytes(1, encode(change));
                insert.setInt(2, rank(change));
                insert.executeUpdate();
            }
            Optional<HlcTimestamp> latest = InMemoryLocalStore.latestIn(change);
            if (latest.isPresent() && findLastIssued().map(last -> latest.get().isAfter(last)).orElse(true)) {
                try (PreparedStatement update = connection.prepareStatement(
                        "UPDATE device_state SET last_wall_time = ?, last_logical = ?, last_replica = ?")) {
                    update.setLong(1, latest.get().wallTime());
                    update.setInt(2, latest.get().logical());
                    update.setString(3, latest.get().replica().value());
                    update.executeUpdate();
                }
            }
        });
    }

    @Override
    public void applyPulled(Priority priority, List<ReliefRecord> records, Cursor cursor) {
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(records, "records");
        Objects.requireNonNull(cursor, "cursor");
        inTransaction(() -> {
            for (ReliefRecord record : records) {
                writeRecord(merged(record));
            }
            try (PreparedStatement upsert = connection.prepareStatement("""
                    INSERT INTO cursors (priority, hub, position) VALUES (?, ?, ?)
                    ON CONFLICT (priority) DO UPDATE SET hub = excluded.hub, position = excluded.position""")) {
                upsert.setString(1, priority.name());
                upsert.setString(2, cursor.hub().value());
                upsert.setLong(3, cursor.position());
                upsert.executeUpdate();
            }
        });
    }

    private ReliefRecord merged(ReliefRecord change) throws SQLException {
        return find(change.id()).map(current -> current.merge(change)).orElse(change);
    }

    private void writeRecord(ReliefRecord record) throws SQLException {
        try (PreparedStatement upsert = connection.prepareStatement(
                "INSERT INTO records (id, data) VALUES (?, ?) ON CONFLICT (id) DO UPDATE SET data = excluded.data")) {
            upsert.setString(1, record.id().toString());
            upsert.setBytes(2, encode(record));
            upsert.executeUpdate();
        }
    }

    @Override
    public Optional<ReliefRecord> get(RecordId id) {
        Objects.requireNonNull(id, "id");
        return read(() -> find(id));
    }

    /** Reads a record inside the current transaction, without ending it. */
    private Optional<ReliefRecord> find(RecordId id) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("SELECT data FROM records WHERE id = ?")) {
            select.setString(1, id.toString());
            try (ResultSet result = select.executeQuery()) {
                return result.next() ? Optional.of(decode(result.getBytes(1))) : Optional.empty();
            }
        }
    }

    @Override
    public List<ReliefRecord> records() {
        return read(() -> {
            List<ReliefRecord> records = new ArrayList<>();
            // IDs are lower-case UUID text, whose order is the order of RecordId.
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT data FROM records ORDER BY id")) {
                while (result.next()) {
                    records.add(decode(result.getBytes(1)));
                }
            }
            return List.copyOf(records);
        });
    }

    @Override
    public List<OutboxEntry> outbox(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be at least 1: " + limit);
        }
        return read(() -> {
            List<OutboxEntry> entries = new ArrayList<>();
            try (PreparedStatement select = connection.prepareStatement(
                    "SELECT sequence, data FROM outbox ORDER BY priority, sequence LIMIT ?")) {
                select.setInt(1, limit);
                try (ResultSet result = select.executeQuery()) {
                    while (result.next()) {
                        entries.add(new OutboxEntry(result.getLong(1), decode(result.getBytes(2))));
                    }
                }
            }
            return List.copyOf(entries);
        });
    }

    @Override
    public int outboxSize() {
        return read(() -> {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT count(*) FROM outbox")) {
                return result.getInt(1);
            }
        });
    }

    @Override
    public void acknowledge(Collection<Long> sequences) {
        List<Long> confirmed = List.copyOf(sequences);
        inTransaction(() -> {
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM outbox WHERE sequence = ?")) {
                for (long sequence : confirmed) {
                    delete.setLong(1, sequence);
                    delete.addBatch();
                }
                delete.executeBatch();
            }
        });
    }

    @Override
    public Optional<Cursor> cursor(Priority priority) {
        Objects.requireNonNull(priority, "priority");
        return read(() -> {
            try (PreparedStatement select = connection.prepareStatement(
                    "SELECT hub, position FROM cursors WHERE priority = ?")) {
                select.setString(1, priority.name());
                try (ResultSet result = select.executeQuery()) {
                    return result.next()
                            ? Optional.of(new Cursor(ReplicaId.of(result.getString(1)), result.getLong(2)))
                            : Optional.empty();
                }
            }
        });
    }

    @Override
    public Optional<Long> lastPulled() {
        return read(() -> {
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT last_pulled FROM device_state")) {
                long startedAt = result.getLong(1);
                return result.wasNull() ? Optional.empty() : Optional.of(startedAt);
            }
        });
    }

    @Override
    public void pulled(long startedAt) {
        inTransaction(() -> notePulled(startedAt));
    }

    @Override
    public void reset(long startedAt) {
        inTransaction(() -> {
            List<ReliefRecord> waiting = new ArrayList<>();
            try (Statement statement = connection.createStatement()) {
                statement.execute("DELETE FROM records");
                statement.execute("DELETE FROM cursors");
                try (ResultSet result = statement.executeQuery("SELECT data FROM outbox ORDER BY sequence")) {
                    while (result.next()) {
                        waiting.add(decode(result.getBytes(1)));
                    }
                }
            }
            for (ReliefRecord change : waiting) {
                writeRecord(merged(change));
            }
            notePulled(startedAt);
        });
    }

    private void notePulled(long startedAt) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement("UPDATE device_state SET last_pulled = ?")) {
            update.setLong(1, startedAt);
            update.executeUpdate();
        }
    }

    @Override
    public Optional<HlcTimestamp> lastIssued() {
        return read(this::findLastIssued);
    }

    /** Reads the last issued timestamp inside the current transaction, without ending it. */
    private Optional<HlcTimestamp> findLastIssued() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT last_wall_time, last_logical, last_replica FROM device_state")) {
            String replica = result.getString(3);
            return replica == null
                    ? Optional.empty()
                    : Optional.of(new HlcTimestamp(result.getLong(1), result.getInt(2), ReplicaId.of(replica)));
        }
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new LocalStoreException("cannot close the store", e);
        }
    }

    private static byte[] encode(ReliefRecord record) {
        return SyncProtos.toProto(record).toByteArray();
    }

    private static ReliefRecord decode(byte[] data) {
        try {
            return SyncProtos.fromProto(io.reliefmesh.sync.grpc.v1.Record.parseFrom(data));
        } catch (InvalidProtocolBufferException e) {
            throw new LocalStoreException("a stored record is damaged", e);
        }
    }

    // Transactions

    private interface Work {
        void run() throws SQLException;
    }

    private interface Query<T> {
        T run() throws SQLException;
    }

    /** Runs {@code work} in a transaction: commits if it finishes, rolls back if it throws. */
    private void inTransaction(Work work) {
        try {
            try {
                work.run();
                connection.commit();
            } catch (SQLException | RuntimeException | Error e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new LocalStoreException("cannot write to the store", e);
        }
    }

    private <T> T read(Query<T> query) {
        try {
            T result = query.run();
            // Ends the read transaction, so the next read sees the latest data.
            connection.commit();
            return result;
        } catch (SQLException e) {
            throw new LocalStoreException("cannot read from the store", e);
        }
    }
}
