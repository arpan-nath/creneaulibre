package com.creneaulibre.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Le démarrage du contexte valide aussi les entités contre le schéma (ddl-auto=validate). */
@IntegrationTest
class SchemaMigrationTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void appliesV1() {
        assertThat(flyway.info().applied()).singleElement().satisfies(migration -> {
            assertThat(migration.getVersion().getVersion()).isEqualTo("1");
            assertThat(migration.getState()).isEqualTo(MigrationState.SUCCESS);
        });
    }

    @Test
    void createsTheSixTables() {
        assertThat(jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = SCHEMA()",
                String.class))
                .contains("clinics", "users", "services", "waitlist_entries", "slots", "slot_offers");
    }
}
