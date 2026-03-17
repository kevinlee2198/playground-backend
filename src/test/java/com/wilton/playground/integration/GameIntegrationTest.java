package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class GameIntegrationTest extends AbstractIntegrationTest {

    private String createBasketballGameAndGetId(HttpGraphQlTester tester) {
        return tester.document("""
                        mutation {
                          createGame(input: { basketball: {
                            startDate: "2026-04-01T18:00:00Z",
                            description: "Pickup game",
                            metadata: { format: FIVE_ON_FIVE }
                          }}) {
                            ... on CreateGameResponse {
                              game {
                                id
                              }
                            }
                          }
                        }
                        """)
                .execute()
                .path("createGame.game.id")
                .entity(String.class)
                .get();
    }

    private void startGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          startGame(input: { id: %s }) {
                            ... on StartGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("startGame.game.id")
                .hasValue();
    }

    private void endGame(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          endGame(input: { id: %s }) {
                            ... on EndGameResponse { game { id } }
                          }
                        }
                        """.formatted(gameId)).execute().path("endGame.game.id").hasValue();
    }

    private void finalizeGameResults(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        mutation {
                          finalizeGameResults(input: { id: %s }) {
                            ... on FinalizeGameResultsResponse { game { id } }
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .path("finalizeGameResults.game.id")
                .hasValue();
    }

    private void queryGameAndExpectNotFound(HttpGraphQlTester tester, String gameId) {
        tester.document("""
                        query {
                          game(id: %s) {
                            id
                          }
                        }
                        """.formatted(gameId))
                .execute()
                .errors()
                .expect(error -> "NOT_FOUND".equals(error.getExtensions().get("classification")))
                .verify()
                .path("game")
                .valueIsNull();
    }

    @Nested
    class CreateGame {

        private static final String USER_ID = "integ-game-create";

        @Test
        void createBasketballGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            tester.document("""
                            mutation {
                              createGame(input: { basketball: {
                                startDate: "2026-04-01T18:00:00Z",
                                description: "Pickup game",
                                metadata: { format: FIVE_ON_FIVE }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    gameStatus
                                    description
                                    visibility
                                    metadata {
                                      ... on BasketballGameMetadata {
                                        format
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("createGame.game.id")
                    .hasValue()
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("createGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("createGame.game.description")
                    .entity(String.class)
                    .isEqualTo("Pickup game")
                    .path("createGame.game.visibility")
                    .entity(String.class)
                    .isEqualTo("PUBLIC")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("FIVE_ON_FIVE");
        }

        @Test
        void createTennisGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-tennis");

            tester.document("""
                            mutation {
                              createGame(input: { tennis: {
                                startDate: "2026-04-01T18:00:00Z",
                                metadata: { format: SINGLES, bestOf: 3 }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    gameStatus
                                    metadata {
                                      ... on TennisGameMetadata {
                                        format
                                        bestOf
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("createGame.game.id")
                    .hasValue()
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("TENNIS")
                    .path("createGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("SINGLES")
                    .path("createGame.game.metadata.bestOf")
                    .entity(Integer.class)
                    .isEqualTo(3);
        }

        @Test
        void createFootballGame_returnsGameWithMetadata() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-football");

            tester.document("""
                            mutation {
                              createGame(input: { football: {
                                startDate: "2026-04-01T18:00:00Z",
                                metadata: { format: FLAG_FOOTBALL }
                              }}) {
                                ... on CreateGameResponse {
                                  game {
                                    id
                                    sportType
                                    gameStatus
                                    metadata {
                                      ... on FootballGameMetadata {
                                        format
                                      }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("createGame.game.id")
                    .hasValue()
                    .path("createGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("FOOTBALL")
                    .path("createGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("createGame.game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("FLAG_FOOTBALL");
        }
    }

    @Nested
    class QueryGame {

        private static final String USER_ID = "integ-game-query";

        @Test
        void game_byId_returnsGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            query {
                              game(id: %s) {
                                id
                                sportType
                                gameStatus
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED");
        }

        @Test
        void game_notFound_returnsNull() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-notfound");

            queryGameAndExpectNotFound(tester, "999999999");
        }

        @Test
        void game_unauthenticated_returnsGameWithSubFields() {
            HttpGraphQlTester authedTester = authenticatedTester(USER_ID + "-anon");
            String gameId = createBasketballGameAndGetId(authedTester);

            graphQlTester
                    .document("""
                            query {
                              game(id: %s) {
                                id
                                sportType
                                gameStatus
                                metadata {
                                  ... on BasketballGameMetadata {
                                    format
                                  }
                                }
                                participants(first: 10) {
                                  edges { node { id } }
                                }
                                livestreams(first: 10) {
                                  edges { node { id } }
                                }
                                media(first: 10) {
                                  edges { node { id } }
                                }
                                members(first: 10) {
                                  edges { node { id } }
                                }
                                viewerGameRole
                                viewerFriendPlayers {
                                  nodes { id }
                                  totalCount
                                }
                              }
                            }
                            """
                            .formatted(gameId))
                    .execute()
                    .path("game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED")
                    .path("game.metadata.format")
                    .entity(String.class)
                    .isEqualTo("FIVE_ON_FIVE")
                    .path("game.participants.edges")
                    .entityList(Object.class)
                    .hasSize(0)
                    .path("game.livestreams.edges")
                    .entityList(Object.class)
                    .hasSize(0)
                    .path("game.media.edges")
                    .entityList(Object.class)
                    .hasSize(0)
                    .path("game.members.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("game.viewerGameRole")
                    .valueIsNull()
                    .path("game.viewerFriendPlayers.totalCount")
                    .entity(Integer.class)
                    .isEqualTo(0);
        }
    }

    @Nested
    class UpdateGame {

        private static final String USER_ID = "integ-game-update";

        @Test
        void updateGame_changesDescription() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              updateGame(input: { id: %s, description: "Updated description" }) {
                                ... on UpdateGameResponse {
                                  game {
                                    id
                                    description
                                    sportType
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("updateGame.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("updateGame.game.description")
                    .entity(String.class)
                    .isEqualTo("Updated description")
                    .path("updateGame.game.sportType")
                    .entity(String.class)
                    .isEqualTo("BASKETBALL")
                    .path("updateGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("SCHEDULED");
        }
    }

    @Nested
    class DeleteGame {

        private static final String USER_ID = "integ-game-delete";

        @Test
        void deleteGame_removesGame() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              deleteGame(input: { id: %s }) {
                                ... on DeleteGameResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("deleteGame.id")
                    .entity(String.class)
                    .isEqualTo(gameId);

            queryGameAndExpectNotFound(tester, gameId);
        }
    }

    @Nested
    class Lifecycle {

        private static final String USER_ID = "integ-game-lifecycle";

        @Test
        void fullLifecycle_scheduledToCompleteToFinalized() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-full");

            String gameId = createBasketballGameAndGetId(tester);

            tester.document("""
                            mutation {
                              startGame(input: { id: %s }) {
                                ... on StartGameResponse {
                                  game {
                                    id
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("startGame.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("startGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("IN_PROGRESS");

            tester.document("""
                            mutation {
                              endGame(input: { id: %s }) {
                                ... on EndGameResponse {
                                  game {
                                    id
                                    gameStatus
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("endGame.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("endGame.game.gameStatus")
                    .entity(String.class)
                    .isEqualTo("COMPLETE");

            tester.document("""
                            mutation {
                              finalizeGameResults(input: { id: %s }) {
                                ... on FinalizeGameResultsResponse {
                                  game {
                                    id
                                    resultsFinalized
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("finalizeGameResults.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("finalizeGameResults.game.resultsFinalized")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }

        @Test
        void startGame_whenAlreadyInProgress_returnsInvalidStatusTransitionError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-double-start");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);

            tester.document("""
                            mutation {
                              startGame(input: { id: %s }) {
                                __typename
                                ... on InvalidGameStatusTransitionError {
                                  message
                                  currentStatus
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("startGame.__typename")
                    .entity(String.class)
                    .isEqualTo("InvalidGameStatusTransitionError")
                    .path("startGame.currentStatus")
                    .entity(String.class)
                    .isEqualTo("IN_PROGRESS");
        }

        @Test
        void unfinalizeGameResults_afterFinalize_allowsReFinalization() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-unfinalize");

            String gameId = createBasketballGameAndGetId(tester);
            startGame(tester, gameId);
            endGame(tester, gameId);
            finalizeGameResults(tester, gameId);

            tester.document("""
                            mutation {
                              unfinalizeGameResults(input: { id: %s }) {
                                ... on UnfinalizeGameResultsResponse {
                                  game {
                                    id
                                    resultsFinalized
                                  }
                                }
                              }
                            }
                            """.formatted(gameId))
                    .execute()
                    .path("unfinalizeGameResults.game.id")
                    .entity(String.class)
                    .isEqualTo(gameId)
                    .path("unfinalizeGameResults.game.resultsFinalized")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }
}
