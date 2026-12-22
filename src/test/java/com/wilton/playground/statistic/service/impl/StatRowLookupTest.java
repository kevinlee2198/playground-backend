package com.wilton.playground.statistic.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.statistic.repository.TennisStatsRepository;
import com.wilton.playground.statistic.service.dto.StatisticEntityId;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class StatRowLookupTest extends AbstractDataJpaTest {

    private static final long USER_A = 1L;
    private static final long USER_B = 2L;

    @Autowired
    private TennisStatsRepository tennisStatsRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private TennisStatsServiceImpl service;
    private long gameOne;
    private long gameTwo;

    @BeforeEach
    void twoPlayersWithStatsInTwoGames() {
        service = new TennisStatsServiceImpl(
                tennisStatsRepository, null, null, null, null, null, null, null, null, null, null);
        insertUser(USER_A);
        insertUser(USER_B);
        gameOne = insertGameWithStats();
        gameTwo = insertGameWithStats();
    }

    @Test
    void noRows_findsNothing() {
        assertThat(service.findAllByGameAndUserIdPairs(Set.of())).isEmpty();
    }

    @Test
    void rowsOfOneGame_findsThoseRows() {
        assertThat(service.findAllByGameAndUserIdPairs(
                        Set.of(new StatisticEntityId(USER_A, gameOne), new StatisticEntityId(USER_B, gameOne))))
                .extracting(
                        stats -> stats.getGame().getId(),
                        stats -> stats.getUser().getId())
                .containsExactly(tuple(gameOne, USER_A), tuple(gameOne, USER_B));
    }

    @Test
    void rowsOfTwoGames_doNotMixTheirPlayers() {
        assertThat(service.findAllByGameAndUserIdPairs(
                        Set.of(new StatisticEntityId(USER_B, gameOne), new StatisticEntityId(USER_A, gameTwo))))
                .extracting(
                        stats -> stats.getGame().getId(),
                        stats -> stats.getUser().getId())
                .containsExactly(tuple(gameOne, USER_B), tuple(gameTwo, USER_A));
    }

    private void insertUser(long id) {
        jdbc.update(
                "INSERT INTO playground_user (id, keycloak_sub, username, first_name, last_name, locale) "
                        + "VALUES (?, ?, ?, 'First', 'Last', 'en')",
                id,
                "test-sub-" + id,
                "player" + id);
    }

    private long insertGameWithStats() {
        long gameId = jdbc.queryForObject(
                "INSERT INTO game (sport_type, game_status, start_date) VALUES ('TENNIS', 'SCHEDULED', NOW()) RETURNING id",
                Long.class);
        jdbc.update(
                "INSERT INTO tennis_stats (game_id, user_id) VALUES (?, ?), (?, ?)", gameId, USER_A, gameId, USER_B);
        return gameId;
    }
}
