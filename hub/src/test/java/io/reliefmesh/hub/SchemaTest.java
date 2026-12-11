package io.reliefmesh.hub;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Checks that the migrations create the tables the hub stores records in. */
@HubIntegrationTest
class SchemaTest {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void createsTheRecordTables() {
        assertThat(columns("records")).containsExactly("id", "kind", "position");
        assertThat(columns("record_fields"))
                .containsExactly("record_id", "field", "value", "wall_time", "logical", "replica");
    }

    @Test
    void appliesEveryMigration() {
        List<String> applied = jdbc.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank")
                .query(String.class)
                .list();

        assertThat(applied).containsExactly("1");
    }

    private List<String> columns(String table) {
        return jdbc.sql("""
                        SELECT column_name FROM information_schema.columns
                        WHERE table_schema = 'public' AND table_name = :table
                        ORDER BY ordinal_position""")
                .param("table", table)
                .query(String.class)
                .list();
    }
}
