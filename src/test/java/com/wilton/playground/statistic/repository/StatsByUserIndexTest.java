package com.wilton.playground.statistic.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class StatsByUserIndexTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "basketball_stats, basketball_stats_user_game_uq",
        "pickleball_stats, uq_pickleball_user_game",
        "tennis_stats, uq_tennis_user_game",
        "volleyball_stats, uq_volleyball_stats_user_game",
        "football_offensive_stats, uq_football_offensive_user_game",
        "football_defensive_stats, uq_football_defensive_user_game",
        "football_special_teams_stats, uq_football_special_teams_user_game",
        "baseball_batting_stats, baseball_batting_stats_user_game_uq",
        "baseball_pitching_stats, baseball_pitching_stats_user_game_uq",
        "baseball_fielding_stats, baseball_fielding_stats_user_game_uq"
    })
    void statsOfOneUser_readThroughTheUniqueKey(String table, String uniqueKey) {
        jdbc.execute("SET LOCAL enable_seqscan = off");

        List<String> plan =
                jdbc.queryForList("EXPLAIN (COSTS OFF) SELECT * FROM " + table + " WHERE user_id = 1", String.class);

        assertThat(plan).as(String.join("\n", plan)).anyMatch(line -> line.contains(uniqueKey));
    }
}
