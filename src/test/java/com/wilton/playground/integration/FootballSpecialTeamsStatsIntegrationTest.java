package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballSpecialTeamsStatsIntegrationTest extends AbstractIntegrationTest {

    private String createFootballFlagGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { football: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Flag football game",
                            metadata: { subtype: FLAG_FOOTBALL }
                          }}) {
                            ... on CreateGameResponse {
                              game { id }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private String addTeamInstanceAndGetId(HttpGraphQlTester tester, String gameId, String name) {
        return tester.document("""
                        mutation {
                          addGameParticipant(input: { teamInstance: {
                            gameId: %s,
                            name: "%s"
                          }}) {
                            ... on AddGameParticipantResponse {
                              participant {
                                ... on TeamInstance { id }
                              }
                            }
                          }
                        }
                        """.formatted(gameId, name))
                .execute()
                .path("addGameParticipant.participant.id")
                .entity(String.class)
                .get();
    }

    private void addPlayerToTeamInstance(HttpGraphQlTester tester, String teamInstanceId, String playerId) {
        tester.document("""
                        mutation {
                          addPlayerToTeamInstance(input: {
                            teamInstanceId: %s,
                            playerId: %s
                          }) {
                            ... on AddPlayerToTeamInstanceResponse {
                              teamInstance { id }
                            }
                          }
                        }
                        """.formatted(teamInstanceId, playerId))
                .execute()
                .path("addPlayerToTeamInstance.teamInstance.id")
                .hasValue();
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse {
                              game { id gameStatus }
                            }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.gameStatus")
                .entity(String.class)
                .isEqualTo("IN_PROGRESS");
    }

    @Nested
    class SaveFootballSpecialTeamsStats {

        private static final String USER_ID = "integ-fb-st-save";

        @Test
        void owner_canSaveSpecialTeamsStats_whenPlayerIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);
            String gameId = createFootballFlagGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, playerId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveFootballSpecialTeamsStats(input: {
                                playerId: %s,
                                gameId: %s,
                                fieldGoalsMade: 3,
                                fieldGoalsAttempted: 4,
                                longestFieldGoal: 52,
                                extraPointsMade: 4,
                                extraPointsAttempted: 4,
                                punts: 5,
                                puntYards: 220
                              }) {
                                __typename
                                ... on SaveFootballSpecialTeamsStatsResponse {
                                  footballSpecialTeamsStats {
                                    id
                                    fieldGoalsMade
                                    fieldGoalsAttempted
                                    longestFieldGoal
                                    extraPointsMade
                                    extraPointsAttempted
                                    punts
                                    puntYards
                                  }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveFootballSpecialTeamsStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballSpecialTeamsStatsResponse")
                    .path("saveFootballSpecialTeamsStats.footballSpecialTeamsStats.fieldGoalsMade")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballSpecialTeamsStats.footballSpecialTeamsStats.fieldGoalsAttempted")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballSpecialTeamsStats.footballSpecialTeamsStats.longestFieldGoal")
                    .entity(Integer.class)
                    .isEqualTo(52)
                    .path("saveFootballSpecialTeamsStats.footballSpecialTeamsStats.extraPointsMade")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballSpecialTeamsStats.footballSpecialTeamsStats.punts")
                    .entity(Integer.class)
                    .isEqualTo(5)
                    .path("saveFootballSpecialTeamsStats.footballSpecialTeamsStats.puntYards")
                    .entity(Integer.class)
                    .isEqualTo(220);
        }

        @Test
        void saveSpecialTeamsStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createFootballFlagGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveFootballSpecialTeamsStats(input: {
                                playerId: %s,
                                gameId: %s,
                                fieldGoalsMade: 2
                              }) {
                                ... on SaveFootballSpecialTeamsStatsResponse {
                                  footballSpecialTeamsStats { id }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .errors()
                    .expect(error ->
                            "INTERNAL_ERROR".equals(error.getExtensions().get("classification")))
                    .verify();
        }

        @Test
        void saveSpecialTeamsStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveFootballSpecialTeamsStats(input: {
                                playerId: %s,
                                gameId: %s,
                                fieldGoalsMade: 2
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveFootballSpecialTeamsStats.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
