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
    void everyRow_belongsToOnePlaceInAGame_andGoesWithIt(StatCategory category) {
        String table = StatSheets.tableOf(category);

        assertThat(jdbc.queryForList(
                        "select pg_get_constraintdef(oid) from pg_constraint"
                                + " where conrelid = ?::regclass and contype in ('f', 'u')",
                        String.class,
                        table))
                .as("Give %s the key that every statistics table has, and no other", table)
                .containsExactlyInAnyOrder(
                        "FOREIGN KEY (athlete_id) REFERENCES game_athlete(id) ON DELETE CASCADE",
                        "UNIQUE (athlete_id)");
        assertThat(jdbc.queryForObject(
                        "select attnotnull from pg_attribute where attrelid = ?::regclass and attname = 'athlete_id'",
                        Boolean.class,
                        table))
                .isTrue();
        assertThat(jdbc.queryForList(
                        "select column_name::text from information_schema.columns where table_name = ?",
                        String.class,
                        table))
                .as("The place in %s already says who and which game", table)
                .doesNotContain("user_id", "game_id");
    }
}
