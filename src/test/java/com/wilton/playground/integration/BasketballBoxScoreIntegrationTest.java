package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class BasketballBoxScoreIntegrationTest extends AbstractIntegrationTest {

    private String createBasketball5v5GameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Pickup game",
                            metadata: { subtype: FIVE_ON_FIVE }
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
    class SaveBoxScore {

        private static final String USER_ID = "integ-bb-boxscore-save";

        @Test
        void owner_canSaveBoxScore_whenPlayerIsParticipant() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            // 1. Get player ID (auto-created with user)
            String playerId = getPlayerIdForUser(tester);

            // 2. Create basketball 5v5 game
            String gameId = createBasketball5v5GameAndGetId(tester);

            // 3. Add team instance and add player to it (making them a game participant)
            String teamId = addTeamInstanceAndGetId(tester, gameId, "Team A");
            addPlayerToTeamInstance(tester, teamId, playerId);

            // 4. Start the game
            startGame(tester, gameId);

            // 5. Save box score
            tester.document("""
                            mutation {
                              saveBasketballBoxScore(input: {
                                playerId: %s,
                                gameId: %s,
                                assists: 10,
                                steals: 3,
                                blocks: 2,
                                threePointersMade: 4,
                                threePointersAttempted: 8,
                                twoPointersMade: 6,
                                twoPointersAttempted: 12,
                                freeThrowsMade: 3,
                                freeThrowsAttempted: 4
                              }) {
                                __typename
                                ... on SaveBasketballBoxScoreResponse {
                                  basketballBoxScore {
                                    id
                                    assists
                                    steals
                                    blocks
                                  }
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveBasketballBoxScore.__typename")
                    .entity(String.class)
                    .isEqualTo("SaveBasketballBoxScoreResponse")
                    .path("saveBasketballBoxScore.basketballBoxScore.assists")
                    .entity(Integer.class)
                    .isEqualTo(10)
                    .path("saveBasketballBoxScore.basketballBoxScore.steals")
                    .entity(Integer.class)
                    .isEqualTo(3)
                    .path("saveBasketballBoxScore.basketballBoxScore.blocks")
                    .entity(Integer.class)
                    .isEqualTo(2);
        }

        @Test
        void saveBoxScore_withoutParticipant_failsWithError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-no-participant");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createBasketball5v5GameAndGetId(tester);
            startGame(tester, gameId);

            // Player is NOT a participant -- should fail
            tester.document("""
                            mutation {
                              saveBasketballBoxScore(input: {
                                playerId: %s,
                                gameId: %s,
                                assists: 5
                              }) {
                                ... on SaveBasketballBoxScoreResponse {
                                  basketballBoxScore { id }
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
        void saveBoxScore_wrongSportType_returnsInvalidSportTypeError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-wrong-sport");

            String playerId = getPlayerIdForUser(tester);
            String gameId = createTennisSinglesGameAndGetId(tester);

            tester.document("""
                            mutation {
                              saveBasketballBoxScore(input: {
                                playerId: %s,
                                gameId: %s,
                                assists: 5
                              }) {
                                __typename
                                ... on InvalidSportTypeError {
                                  message
                                }
                              }
                            }
                            """.formatted(playerId, gameId))
                    .execute()
                    .path("saveBasketballBoxScore.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidSportTypeError");
        }
    }
}
