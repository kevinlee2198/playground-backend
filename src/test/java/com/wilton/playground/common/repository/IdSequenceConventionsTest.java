package com.wilton.playground.common.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class IdSequenceConventionsTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void noSequence_keepsARangeOfIdsForEachConnection() {
        List<String> cached =
                jdbc.queryForList("SELECT sequencename FROM pg_sequences WHERE cache_size > 1", String.class);

        assertThat(cached)
                .as("Create these without CACHE: with it, a row made later can get a lower id than one made before it")
                .isEmpty();
    }
}
