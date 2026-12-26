package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ScoredSideDeleteIntegrationTest extends AbstractGameRecordingIntegrationTest {

    private enum Sport {
        TENNIS("tennis", "{ tennisSets: [{ games: 6 }] }", "tennis_score_set"),
        PICKLEBALL("pickleball", "{ sets: [{ points: 11 }] }", "sets_score_set");

        private final String field;
        private final String score;
        private final String setTable;

        Sport(String field, String score, String setTable) {
            this.field = field;
            this.score = score;
            this.setTable = setTable;
        }
    }

    private Account owner;

    @BeforeEach
    void setUp() {
        owner = account("scored-side-delete-owner");
    }

    @ParameterizedTest
    @EnumSource
    void removeGameParticipant_deletesTheParticipantAndItsScores(Sport sport) {
        Sides sides = scoredSingles(sport);

        assertThat(mutationTypename(
                        owner, "removeGameParticipant(input: { individual: { id: %d } })".formatted(sides.first())))
                .isEqualTo("RemoveGameParticipantResponse");

        assertThat(setRows(sport)).isOne();
    }

    @ParameterizedTest
    @EnumSource
    void removeGameParticipant_deletesTheTeamAndItsScores(Sport sport) {
        Sides sides = scoredDoubles(sport);

        assertThat(mutationTypename(
                        owner, "removeGameParticipant(input: { teamInstance: { id: %d } })".formatted(sides.first())))
                .isEqualTo("RemoveGameParticipantResponse");

        assertThat(setRows(sport)).isOne();
    }

    @ParameterizedTest
    @EnumSource
    void deleteGame_singles_deletesTheGameAndItsScores(Sport sport) {
        assertDeletedWithItsScores(sport, scoredSingles(sport));
    }

    @ParameterizedTest
    @EnumSource
    void deleteGame_doubles_deletesTheGameAndItsScores(Sport sport) {
        assertDeletedWithItsScores(sport, scoredDoubles(sport));
    }

    private void assertDeletedWithItsScores(Sport sport, Sides sides) {
        assertThat(mutationTypename(owner, "deleteGame(input: { id: %s })".formatted(sides.gameId())))
                .isEqualTo("DeleteGameResponse");

        assertThat(setRows(sport)).isZero();
    }

    private Sides scoredSingles(Sport sport) {
        return scored(sport, plannedSingles(owner, sport.field));
    }

    private Sides scoredDoubles(Sport sport) {
        return scored(sport, plannedTeams(owner, sport.field, "{ format: DOUBLES }", "PUBLIC"));
    }

    private Sides scored(Sport sport, Sides sides) {
        assertThat(mutationTypename(owner, saveGameScore(sides, sport.score, sport.score)))
                .isEqualTo("SaveGameScoreResponse");
        assertThat(setRows(sport)).isEqualTo(2);
        return sides;
    }

    private long setRows(Sport sport) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + sport.setTable, Long.class);
    }
}
