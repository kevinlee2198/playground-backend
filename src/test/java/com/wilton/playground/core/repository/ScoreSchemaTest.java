package com.wilton.playground.core.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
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
    private TeamInstanceRepository teamInstanceRepository;

    @Autowired
    private IndividualParticipantRepository individualParticipantRepository;

    private Long teamId;
    private Long playerId;

    @BeforeEach
    void seedSides() {
        Game game = new Game();
        game.setSportType(SportType.TENNIS);
        game.setStartDate(Instant.parse("2026-04-19T10:00:00Z"));
        game.setTimeZone("UTC");
        gameRepository.save(game);
        TeamInstance team = new TeamInstance();
        team.setGame(game);
        team.setSideNumber(1);
        teamId = teamInstanceRepository.saveAndFlush(team).getId();
        IndividualParticipant player = new IndividualParticipant();
        player.setGame(game);
        player.setSideNumber(1);
        player.setVacatedAt(Instant.parse("2026-04-19T11:00:00Z"));
        playerId = individualParticipantRepository.saveAndFlush(player).getId();
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void bothSides_violate_one_side(String table, String total) {
        assertViolates(() -> insertScore(table, total, teamId, playerId, 1), table + "_one_side");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void noSide_violates_one_side(String table, String total) {
        assertViolates(() -> insertScore(table, total, null, null, 1), table + "_one_side");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points, 1000", "sets_score, sets_won, 26", "tennis_score, sets_won, 26"})
    void totalTooHigh_violates_range(String table, String total, int tooHigh) {
        assertViolates(() -> insertScore(table, total, teamId, null, tooHigh), table + "_range");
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
    void secondScoreOfATeam_violates_unique(String table, String total) {
        insertScore(table, total, teamId, null, 1);

        assertViolates(() -> insertScore(table, total, teamId, null, 2), table + "_team_instance_id_key");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void secondScoreOfAPlayer_violates_unique(String table, String total) {
        insertScore(table, total, null, playerId, 1);

        assertViolates(() -> insertScore(table, total, null, playerId, 2), table + "_individual_participant_id_key");
    }

    @ParameterizedTest
    @CsvSource({"points_score, points", "sets_score, sets_won", "tennis_score, sets_won"})
    void deletedSides_takeTheirScores(String table, String total) {
        insertScore(table, total, teamId, null, 1);
        insertScore(table, total, null, playerId, 1);

        jdbc.update("DELETE FROM team_instance WHERE id = ?", teamId);
        jdbc.update("DELETE FROM individual_participant WHERE id = ?", playerId);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class))
                .isZero();
    }

    private Long insertScore(String table, String totalColumn, Long team, Long player, int total) {
        return jdbc.queryForObject(
                "INSERT INTO %s (team_instance_id, individual_participant_id, %s) VALUES (?, ?, ?) RETURNING id"
                        .formatted(table, totalColumn),
                Long.class,
                team,
                player,
                total);
    }

    private void insertSet(String table, int setNumber, String columns, String values) {
        Long scoreId = insertScore(table, "sets_won", teamId, null, 1);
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
