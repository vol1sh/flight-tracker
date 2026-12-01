package com.tracker.flight.repository;

import com.tracker.flight.AbstractIntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class DatabaseMigrationIT extends AbstractIntegrationTest {
    @Autowired JdbcTemplate sql;
    @Autowired Flyway flyway;

    @Test void migrationsExistAreSuccessfulAndSchemaIsReady() {
        Integer successful = sql.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE", Integer.class);
        assertThat(successful).isNotNull().isPositive();
        assertThat(sql.queryForObject("SELECT to_regclass('public.flights')", String.class)).isEqualTo("flights");
        assertThat(sql.queryForObject("SELECT to_regclass('public.flight_status_logs')", String.class)).isEqualTo("flight_status_logs");
        assertThat(sql.queryForObject("SELECT to_regclass('public.email_subscriptions')", String.class)).isEqualTo("email_subscriptions");
        assertThat(flyway.info().pending()).isEmpty();
    }
}
