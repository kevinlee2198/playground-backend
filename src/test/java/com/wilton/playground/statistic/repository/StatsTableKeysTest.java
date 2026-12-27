package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.statistic.domain.StatSheets;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class StatsTableKeysTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @EnumSource
    void everyTable_isDeletedWithItsPlayerAndGame_hasOneRowForBoth_andAnIndexForEach(StatCategory category) {
        String table = StatSheets.tableOf(category);

        assertThat(jdbc.queryForList(
                        "select pg_get_constraintdef(oid) from pg_constraint where conrelid = ?::regclass",
                        String.class,
                        table))
                .as("Give %s the keys that every statistics table has", table)
                .contains(
                        "FOREIGN KEY (user_id) REFERENCES playground_user(id) ON DELETE CASCADE",
                        "FOREIGN KEY (game_id) REFERENCES game(id) ON DELETE CASCADE",
                        "UNIQUE (user_id, game_id)");
        assertThat(jdbc.queryForList("select indexdef from pg_indexes where tablename = ?", String.class, table))
                .as("Give %s an index on game_id", table)
                .anyMatch(index -> index.endsWith("(game_id)"));
    }
}
