package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class ScoredSideDeleteIntegrationTest extends AbstractIntegrationTest {

    private enum Sport {
        TENNIS(
                "tennis",
                "{ setsWon: 1, sets: [{ gamesWon: 6 }] }",
                "tennis_set_score",
                "tennis_individual_metadata_id",
                "tennis_team_metadata_id"),
        PICKLEBALL(
                "pickleball",
                "{ gamesWon: 1, games: [{ pointsScored: 11 }] }",
                "pickleball_game_score",
                "pickleball_individual_metadata_id",
                "pickleball_team_metadata_id");

        private final String field;
        private final String score;
        private final String scoreTable;
        private final String individualColumn;
        private final String teamColumn;

        Sport(String field, String score, String scoreTable, String individualColumn, String teamColumn) {
            this.field = field;
            this.score = score;
            this.scoreTable = scoreTable;
            this.individualColumn = individualColumn;
            this.teamColumn = teamColumn;
        }
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpGraphQlTester owner;
    private Long ownerId;

    @BeforeEach
    void setUp() {
        owner = authenticatedTester("scored-side-delete-owner");
        ownerId = getCurrentUserId(owner);
    }

    @Nested
    class RemoveScoredSinglesParticipant {

        @ParameterizedTest
        @EnumSource(Sport.class)
        void removeGameParticipant_deletesTheParticipantAndItsScores(Sport sport) {
            String participantId = scoredSinglesParticipant(sport);

            assertTypename(
                    "removeGameParticipant(input: { individual: { id: %s } })".formatted(participantId),
                    "RemoveGameParticipantResponse");

            assertThat(individualScoreRows(sport, participantId)).isZero();
        }

        @ParameterizedTest
        @EnumSource(Sport.class)
        void removeGameParticipants_deletesTheParticipantsAndTheirScores(Sport sport) {
            String participantId = scoredSinglesParticipant(sport);

            assertTypename(
                    "removeGameParticipants(input: { individuals: { ids: [%s] } })".formatted(participantId),
                    "RemoveGameParticipantsResponse");

            assertThat(individualScoreRows(sport, participantId)).isZero();
        }
    }

    @Nested
    class RemoveScoredDoublesTeam {

        @ParameterizedTest
        @EnumSource(Sport.class)
        void removeGameParticipant_deletesTheTeamAndItsScores(Sport sport) {
            String teamId = scoredDoublesTeam(sport);

            assertTypename(
                    "removeGameParticipant(input: { teamInstance: { id: %s } })".formatted(teamId),
                    "RemoveGameParticipantResponse");

            assertThat(teamScoreRows(sport, teamId)).isZero();
        }

        @ParameterizedTest
        @EnumSource(Sport.class)
        void removeGameParticipants_deletesTheTeamsAndTheirScores(Sport sport) {
            String teamId = scoredDoublesTeam(sport);

            assertTypename(
                    "removeGameParticipants(input: { teamInstances: { ids: [%s] } })".formatted(teamId),
                    "RemoveGameParticipantsResponse");

            assertThat(teamScoreRows(sport, teamId)).isZero();
        }
    }

    @Nested
    class DeleteScoredGame {

        @ParameterizedTest
        @EnumSource(Sport.class)
        void deleteGame_singles_deletesTheGameAndItsScores(Sport sport) {
            String gameId = createGame(sport, "SINGLES");
            String participantId = addScoredIndividual(sport, gameId);

            assertTypename("deleteGame(input: { id: %s })".formatted(gameId), "DeleteGameResponse");

            assertThat(individualScoreRows(sport, participantId)).isZero();
        }

        @ParameterizedTest
        @EnumSource(Sport.class)
        void deleteGame_doubles_deletesTheGameAndItsScores(Sport sport) {
            String gameId = createGame(sport, "DOUBLES");
            String teamId = addScoredTeam(sport, gameId);

            assertTypename("deleteGame(input: { id: %s })".formatted(gameId), "DeleteGameResponse");

            assertThat(teamScoreRows(sport, teamId)).isZero();
        }
    }

    private String scoredSinglesParticipant(Sport sport) {
        return addScoredIndividual(sport, createGame(sport, "SINGLES"));
    }

    private String scoredDoublesTeam(Sport sport) {
        return addScoredTeam(sport, createGame(sport, "DOUBLES"));
    }

    private String createGame(Sport sport, String format) {
        return owner.document("""
                        mutation {
                          createGame(input: { %s: {
                            requestId: "%s",
                            startDate: "2026-04-01T18:00:00Z",
                            metadata: { format: %s }
                          }}) {
                            ... on CreateGameResponse { game { id } }
                          }
                        }
                        """.formatted(sport.field, UUID.randomUUID(), format))
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String addScoredIndividual(Sport sport, String gameId) {
        String participantId = owner.document("""
                        mutation {
                          addGameParticipant(input: { individual: { gameId: %s, userId: %s } }) {
                            ... on AddGameParticipantResponse {
                              participant { ... on IndividualParticipant { id } }
                            }
                          }
                        }
                        """.formatted(gameId, ownerId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        assertTypename(
                "updateGameParticipant(input: { individual: { id: %s, metadata: { %s: %s } } })"
                        .formatted(participantId, sport.field, sport.score),
                "UpdateGameParticipantResponse");
        assertThat(individualScoreRows(sport, participantId)).isOne();
        return participantId;
    }

    private String addScoredTeam(Sport sport, String gameId) {
        String teamId = owner.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: { requestId: "%s", gameId: %s, name: "Scored Team" } }) {
                            ... on AddGameParticipantResponse {
                              participant { ... on TeamInstance { id } }
                            }
                          }
                        }
                        """.formatted(UUID.randomUUID(), gameId))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
        assertTypename(
                "updateGameParticipant(input: { teamInstance: { id: %s, metadata: { %s: %s } } })"
                        .formatted(teamId, sport.field, sport.score),
                "UpdateGameParticipantResponse");
        assertThat(teamScoreRows(sport, teamId)).isOne();
        return teamId;
    }

    private void assertTypename(String mutation, String typename) {
        owner.document("mutation { result: %s { __typename } }".formatted(mutation))
                .execute()
                .path("result.__typename")
                .entity(String.class)
                .isEqualTo(typename);
    }

    private long individualScoreRows(Sport sport, String participantId) {
        return scoreRows(sport.scoreTable, sport.individualColumn, participantId);
    }

    private long teamScoreRows(Sport sport, String teamId) {
        return scoreRows(sport.scoreTable, sport.teamColumn, teamId);
    }

    private long scoreRows(String table, String column, String sideId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ?", Long.class, Long.parseLong(sideId));
    }
}
