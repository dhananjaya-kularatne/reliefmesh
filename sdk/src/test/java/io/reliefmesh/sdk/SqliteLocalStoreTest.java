package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.model.Priority;
import io.reliefmesh.model.ReliefRecord;
import io.reliefmesh.sync.Cursor;
import io.reliefmesh.sync.grpc.SyncProtos;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteLocalStoreTest extends LocalStoreContract {

    @TempDir
    Path directory;

    private int files;

    @Override
    LocalStore newStore() {
        files++;
        return SqliteLocalStore.open(directory.resolve("device-" + files + ".db"));
    }

    @Test
    void everythingSurvivesARestart() {
        Path file = directory.resolve("restart.db");
        try (LocalStore before = SqliteLocalStore.open(file)) {
            before.applyLocal(rescue(1));
            before.applyLocal(rescue(1).setDelta("people", "6", at(5_000, KAMAL)));
            before.acknowledge(List.of(1L));
            before.applyPulled(Priority.URGENT, List.of(rescue(2)), new Cursor(COLOMBO, 7));
            before.pulled(9_000);
        }

        try (LocalStore after = SqliteLocalStore.open(file)) {
            assertThat(after.get(id(1)).orElseThrow().get("people")).contains("6");
            assertThat(after.get(id(2))).contains(rescue(2));
            assertThat(after.outbox(10)).extracting(OutboxEntry::sequence).containsExactly(2L);
            assertThat(after.cursor(Priority.URGENT)).contains(new Cursor(COLOMBO, 7));
            assertThat(after.cursor(Priority.ROUTINE)).isEmpty();
            assertThat(after.lastIssued()).contains(at(5_000, KAMAL));
            assertThat(after.lastPulled()).contains(9_000L);
        }
    }

    @Test
    void upgradesAStoreFromVersion1() throws Exception {
        Path file = directory.resolve("version-1.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             Statement statement = connection.createStatement()) {
            // The tables exactly as version 1 created them.
            statement.execute("CREATE TABLE records (id TEXT PRIMARY KEY, data BLOB NOT NULL)");
            statement.execute("CREATE TABLE outbox (sequence INTEGER PRIMARY KEY AUTOINCREMENT, data BLOB NOT NULL)");
            statement.execute("""
                    CREATE TABLE device_state (
                        id              INTEGER PRIMARY KEY CHECK (id = 1),
                        cursor_hub      TEXT,
                        cursor_position INTEGER,
                        last_wall_time  INTEGER,
                        last_logical    INTEGER,
                        last_replica    TEXT)""");
            statement.execute("INSERT INTO device_state VALUES (1, 'hub-colombo', 9, 1000, 0, 'phone-kamal')");
            try (PreparedStatement insert = connection.prepareStatement("INSERT INTO outbox (data) VALUES (?)")) {
                for (ReliefRecord change : List.of(supply(1), rescue(2))) {
                    insert.setBytes(1, SyncProtos.toProto(change).toByteArray());
                    insert.executeUpdate();
                }
            }
            statement.execute("PRAGMA user_version = 1");
        }

        try (LocalStore store = SqliteLocalStore.open(file)) {
            assertThat(store.outbox(10)).containsExactly(new OutboxEntry(2, rescue(2)), new OutboxEntry(1, supply(1)));
            assertThat(store.cursor(Priority.URGENT)).contains(new Cursor(COLOMBO, 9));
            assertThat(store.cursor(Priority.ROUTINE)).contains(new Cursor(COLOMBO, 9));
            assertThat(store.lastIssued()).contains(at(1_000, KAMAL));
            assertThat(store.lastPulled()).as("unknown, so the next sync starts over").isEmpty();
        }
    }

    @Test
    void createsItsFile() {
        Path file = directory.resolve("new.db");

        SqliteLocalStore.open(file).close();

        assertThat(file).exists();
    }

    @Test
    void refusesAStoreFromANewerVersion() throws Exception {
        Path file = directory.resolve("newer.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA user_version = " + (SqliteLocalStore.SCHEMA_VERSION + 1));
        }

        assertThatThrownBy(() -> SqliteLocalStore.open(file))
                .isInstanceOf(LocalStoreException.class)
                .hasMessageContaining("only knows version");
        assertThat(Files.size(file)).isPositive();
    }
}
