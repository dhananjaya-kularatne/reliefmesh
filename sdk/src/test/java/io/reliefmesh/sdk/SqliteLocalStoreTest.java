package io.reliefmesh.sdk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.reliefmesh.sync.Cursor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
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
            before.acknowledge(1);
            before.applyPulled(List.of(rescue(2)), new Cursor(COLOMBO, 7));
        }

        try (LocalStore after = SqliteLocalStore.open(file)) {
            assertThat(after.get(id(1)).orElseThrow().get("people")).contains("6");
            assertThat(after.get(id(2))).contains(rescue(2));
            assertThat(after.outbox(10)).extracting(OutboxEntry::sequence).containsExactly(2L);
            assertThat(after.cursor()).contains(new Cursor(COLOMBO, 7));
            assertThat(after.lastIssued()).contains(at(5_000, KAMAL));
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
