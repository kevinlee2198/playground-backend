package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FootballDefensiveStatsIntegrationTest extends AbstractIntegrationTest {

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
    class SaveFootballDefensiveStats {

        private static final String USER_ID = "integ-fb-def-save";

        @Test
        void owner_canSaveDefensiveStats_whenPlayerIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);
            String gameId = createFootballFlagGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, playerId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveFootballDefensiveStats(input: {
                                playerId: %s,
                                gameId: %s,
                                soloTackles: 6,
                                assistedTackles: 3,
                                sacks: 2,
                                tacklesForLoss: 4,
                                interceptions: 1,
                                interceptionReturnYards: 18
                              }) {
                                __typename
                                ... on SaveFootballDefensiveStatsResponse {
                                  footballDefensiveStats {
                                    id
                                    soloTackles
                                    assistedTackles
                                    sacks
                                    tacklesForLoss
                                    interceptions
                                    interceptionReturnYards
                                  }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveFootballDefensiveStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveFootballDefensiveStatsResponse")
                    .path("saveFootballDefensiveStats.footballDefensiveStats.soloTackles")
                    .entity(Integer.class)
                    .isEqualTo(6)
                    .path("saveFootballDefensiveStats.footballDefensiveStats.assistedTackles")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveFootballDefensiveStats.footballDefensiveStats.sacks")
                    .entity(Integer.class)
                    .isEqualTo(2)
                    .path("saveFootballDefensiveStats.footballDefensiveStats.tacklesForLoss")
                    .entity(Integer.class)
                    .isEqualTo(4)
                    .path("saveFootballDefensiveStats.footballDefensiveStats.interceptions")
                    .entity(Integer.class)
                    .isEqualTo(1)
                    .path("saveFootballDefensiveStats.footballDefensiveStats.interceptionReturnYards")
                    .entity(Integer.class)
                    .isEqualTo(18);
        }

        @Test
        void saveDefensiveStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createFootballFlagGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveFootballDefensiveStats(input: {
                                playerId: %s,
                                gameId: %s,
                                soloTackles: 3
                              }) {
                                ... on SaveFootballDefensiveStatsResponse {
                                  footballDefensiveStats { id }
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
        void saveDefensiveStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveFootballDefensiveStats(input: {
                                playerId: %s,
                                gameId: %s,
                                soloTackles: 3
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveFootballDefensiveStats.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
