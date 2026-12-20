package com.howtosay.business;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Explicit opt-in: Spring applies pending migrations to the configured MySQL schema before this test. */
@EnabledIfSystemProperty(named = "hts.mysql.smoke", matches = "true")
@SpringBootTest(properties = "agent.mode=stub")
class FlywayMigrationTest {
    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test
    void migrationsAreValidAndBusinessTablesExist() {
        flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM flyway_schema_history
                WHERE version = '1' AND script = 'V1__init_business.sql' AND success = 1
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'
                """, String.class)).contains("users", "rooms", "room_members", "join_requests",
                "rounds", "room_events", "round_members", "answers", "ballots", "answer_reuse", "decision_jobs", "agent_history_cleanup");
    }
}
