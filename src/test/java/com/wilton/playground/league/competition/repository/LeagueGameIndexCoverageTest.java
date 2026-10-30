package com.wilton.playground.league.competition.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class LeagueGameIndexCoverageTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @CsvSource({
        "game, season_id",
        "game_result_audit, actor_id",
        "game_result, forfeit_winner_team_instance_id",
        "game_result, reported_by_id",
        "game_result, confirmed_by_id"
    })
    void foreignKeyColumn_isLeadingColumnOfAnIndex(String table, String column) {
        Boolean indexed = jdbc.queryForObject("""
                select exists (
                  select 1 from pg_index i
                  join pg_attribute a on a.attrelid = i.indrelid and a.attnum = i.indkey[0]
                  where i.indrelid = ?::regclass and a.attname = ?)
                """, Boolean.class, table, column);

        assertThat(indexed).as("%s.%s needs an index led by it", table, column).isTrue();
    }
}
