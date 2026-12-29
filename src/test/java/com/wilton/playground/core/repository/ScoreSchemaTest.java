package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import java.time.Instant;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@Tag("conventions")
class ScoreSchemaTest extends AbstractDataJpaTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private GameSideRepository gameSideRepository;

    private Long sideId;

    @BeforeEach
    void seedSide() {
        Game game = new Game();
        game.setSportType(SportType.TENNIS);
        game.setStartDate(Instant.parse("2026-04-19T10:00:00Z"));
        game.setTimeZone("UTC");
        gameRepository.save(game);
        GameSide side = new GameSide();
        side.setGame(game);
        side.setSideNumber(1);
        sideId = gameSideRepository.saveAndFlush(side).getId();
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void noSide_violates_not_null(String table, String total) {
        assertViolates(() -> insertScore(table, total, null, 1), "\"side_id\" of relation \"" + table + "\"");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points, 1000", "sets_score, sets_won, 26", "tennis_score, sets_won, 26"})
    void totalTooHigh_violates_range(String table, String total, int tooHigh) {
        assertViolates(() -> insertScore(table, total, sideId, tooHigh), table + "_range");
    }

    @ParameterizedTest
    @CsvSource({"sets_score, points, 0", "sets_score, points, 26", "tennis_score, games, 0", "tennis_score, games, 26"})
    void setNumberOutsideOneTo25_violates_number(String table, String column, int setNumber) {
        assertViolates(() -> insertSet(table, setNumber, column, "6"), table + "_set_number");
    }

    @ParameterizedTest
    @CsvSource({
        "sets_score, points, 1000",
        "tennis_score, games, 100",
        "tennis_score, 'games, tiebreak_points', '7, 100'"
    })
    void setTooHigh_violates_range(String table, String columns, String values) {
        assertViolates(() -> insertSet(table, 1, columns, values), table + "_set_range");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void secondScoreOfASide_violates_unique(String table, String total) {
        insertScore(table, total, sideId, 1);

        assertViolates(() -> insertScore(table, total, sideId, 2), table + "_side_id_key");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void aDeletedSide_takesItsScore(String table, String total) {
        insertScore(table, total, sideId, 1);

        jdbc.update("DELETE FROM game_side WHERE id = ?", sideId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class))
                .isZero();
    }

    private Long insertScore(String table, String totalColumn, Long side, int total) {
        return jdbc.queryForObject(
                "INSERT INTO %s (side_id, %s) VALUES (?, ?) RETURNING id".formatted(table, totalColumn),
                Long.class,
                side,
                total);
    }

    private void insertSet(String table, int setNumber, String columns, String values) {
        Long scoreId = insertScore(table, "sets_won", sideId, 1);
        jdbc.update(
                "INSERT INTO %1$s_set (%1$s_id, set_number, %2$s) VALUES (?, ?, %3$s)"
                        .formatted(table, columns, values),
                scoreId,
                setNumber);
    }

    private static void assertViolates(ThrowingCallable insert, String constraint) {
        assertThatThrownBy(insert)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(constraint);
    }
}
