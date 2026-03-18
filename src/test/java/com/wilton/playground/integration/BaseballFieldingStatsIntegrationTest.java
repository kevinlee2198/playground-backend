package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class BaseballFieldingStatsIntegrationTest extends AbstractIntegrationTest {

    private String createBaseballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { baseball: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Pickup baseball game",
                            metadata: { innings: 9 }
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
    class SaveBaseballFieldingStats {

        private static final String USER_ID = "integ-bb-fielding-save";

        @Test
        void owner_canSaveFieldingStats_whenPlayerIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);
            String gameId = createBaseballGameAndGetId(tester);
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Home Team");
            addPlayerToTeamInstance(tester, teamId, playerId);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveBaseballFieldingStats(input: {
                                playerId: %s,
                                gameId: %s,
                                putouts: 8,
                                assists: 3,
                                errors: 1
                              }) {
                                __typename
                                ... on SaveBaseballFieldingStatsResponse {
                                  baseballFieldingStats {
                                    id
                                    putouts
                                    assists
                                    errors
                                    fieldingPercentage
                                  }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveBaseballFieldingStats.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveBaseballFieldingStatsResponse")
                    .path("saveBaseballFieldingStats.baseballFieldingStats.putouts")
                    .entity(Integer.class)
                    .isEqualTo(8)
                    .path("saveBaseballFieldingStats.baseballFieldingStats.assists")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveBaseballFieldingStats.baseballFieldingStats.errors")
                    .entity(Integer.class)
                    .isEqualTo(1);
        }

        @Test
        void saveFieldingStats_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createBaseballGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              saveBaseballFieldingStats(input: {
                                playerId: %s,
                                gameId: %s,
                                putouts: 5
                              }) {
                                ... on SaveBaseballFieldingStatsResponse {
                                  baseballFieldingStats { id }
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
        void saveFieldingStats_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveBaseballFieldingStats(input: {
                                playerId: %s,
                                gameId: %s,
                                putouts: 5
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveBaseballFieldingStats.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
