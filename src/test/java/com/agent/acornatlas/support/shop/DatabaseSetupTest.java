package com.agent.acornatlas.support.shop;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;

import com.agent.acornatlas.support.testing.OfflineSpringBootTest;

/**
 * The database the app starts with: domain tables, seed data that is safe to run again, and
 * the Spring AI session tables.
 */
@OfflineSpringBootTest
@DirtiesContext
class DatabaseSetupTest {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DataSource dataSource;

    @Test
    void sessionTablesAreCreated() {
        Integer tables = jdbc.sql("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
                WHERE TABLE_NAME IN ('AI_SESSION', 'AI_SESSION_EVENT')
                """).query(Integer.class).single();

        assertThat(tables).isEqualTo(2);
    }

    @Test
    void reseedingKeepsOrderStatusAndAddressButRefreshesTimestamps() {
        // An approved change, then an old timestamp, as if days had passed
        jdbc.sql("""
                UPDATE customer_order SET status = 'CANCELLED', address = 'New address',
                    ordered_at = TIMESTAMP '2020-01-01 00:00:00'
                WHERE id = 'AA-1044'
                """).update();

        new ResourceDatabasePopulator(new ClassPathResource("data.sql")).execute(dataSource);

        assertThat(jdbc.sql("SELECT status FROM customer_order WHERE id = 'AA-1044'")
            .query(String.class).single()).isEqualTo("CANCELLED");
        assertThat(jdbc.sql("SELECT address FROM customer_order WHERE id = 'AA-1044'")
            .query(String.class).single()).isEqualTo("New address");
        assertThat(jdbc.sql("SELECT ordered_at FROM customer_order WHERE id = 'AA-1044'")
            .query(LocalDateTime.class).single()).isAfter(LocalDateTime.now().minusDays(2));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM customer_order").query(Integer.class).single()).isEqualTo(4);
    }

}
