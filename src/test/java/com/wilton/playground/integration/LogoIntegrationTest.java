package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LogoIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void noTableKeepsALogoResourceIdColumn() {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.columns"
                        + " where column_name = 'logo_resource_id' and table_schema = current_schema()",
                Integer.class);

        assertThat(count).isZero();
    }
}
