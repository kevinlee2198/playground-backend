package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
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
        String gameId = createGame(sport, "SINGLES");
        for (Account player : new Account[] {owner, account("scored-side-delete-opponent")}) {
            add("individual: { gameId: %s, userId: %d }".formatted(gameId, player.id()));
        }
        return scored(sport, sidesOf(gameId, "individual_participant"));
    }

    private Sides scoredDoubles(Sport sport) {
        String gameId = createGame(sport, "DOUBLES");
        for (String name : new String[] {"Aces", "Kings"}) {
            add("teamInstance: { requestId: \"%s\", gameId: %s, name: \"%s\" }"
                    .formatted(UUID.randomUUID(), gameId, name));
        }
        return scored(sport, sidesOf(gameId, "team_instance"));
    }

    private Sides scored(Sport sport, Sides sides) {
        assertThat(mutationTypename(owner, saveGameScore(sides, sport.score, sport.score)))
                .isEqualTo("SaveGameScoreResponse");
        assertThat(setRows(sport)).isEqualTo(2);
        return sides;
    }

    private void add(String participant) {
        assertThat(mutationTypename(owner, "addGameParticipant(input: { %s })".formatted(participant)))
                .isEqualTo("AddGameParticipantResponse");
    }

    private String createGame(Sport sport, String format) {
        Map<String, Object> created = mutation(
                owner,
                "createGame(input: { %s: { requestId: \"%s\", startDate: \"2026-04-01T18:00:00Z\", metadata: { format: %s } } })"
                        .formatted(sport.field, UUID.randomUUID(), format),
                "... on CreateGameResponse { game { id } }");
        return (String) map(created.get("game")).get("id");
    }

    private long setRows(Sport sport) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + sport.setTable, Long.class);
    }
}
