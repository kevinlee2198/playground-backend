package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class PlayerIntegrationTest extends AbstractIntegrationTest {

    private String createPlayerAndGetId(HttpGraphQlTester tester, String inputFields) {
        return tester.document("""
                        mutation {
                          createPlayer(input: { %s }) {
                            ... on CreatePlayerResponse {
                              player {
                                id
                              }
                            }
                          }
                        }
                        """.formatted(inputFields))
                .execute()
                .path("createPlayer.player.id")
                .entity(String.class)
                .get();
    }

    @Nested
    class CreatePlayer {

        private static final String USER_ID = "integ-player-create";

        @Test
        void createPlayer_thenQueryById_returnsPlayer() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = createPlayerAndGetId(tester, "age: 25, height: 180.5, weight: 75.0");

            tester.document("""
                            query {
                              player(id: %s) {
                                id
                                age
                                height
                                weight
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .path("player.id")
                    .entity(String.class)
                    .isEqualTo(playerId)
                    .path("player.age")
                    .entity(Integer.class)
                    .isEqualTo(25)
                    .path("player.height")
                    .entity(Float.class)
                    .isEqualTo(180.5f)
                    .path("player.weight")
                    .entity(Float.class)
                    .isEqualTo(75.0f);
        }

        @Test
        void createPlayer_duplicate_returnsPlayerAlreadyExistsError() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-dup");

            createPlayerAndGetId(tester, "age: 25");

            tester.document("""
                            mutation {
                              createPlayer(input: { age: 26 }) {
                                ... on PlayerAlreadyExistsError {
                                  __typename
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("createPlayer.__typename")
                    .entity(String.class)
                    .isEqualTo("PlayerAlreadyExistsError");
        }
    }

    @Nested
    class UpdatePlayer {

        private static final String USER_ID = "integ-player-update";

        @Test
        void updatePlayer_changesFields() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = createPlayerAndGetId(tester, "age: 25, height: 180.5");

            tester.document("""
                            mutation {
                              updatePlayer(input: { id: %s, age: 26, weight: 80.0 }) {
                                ... on UpdatePlayerResponse {
                                  player {
                                    id
                                    age
                                    height
                                    weight
                                  }
                                }
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .path("updatePlayer.player.id")
                    .entity(String.class)
                    .isEqualTo(playerId)
                    .path("updatePlayer.player.age")
                    .entity(Integer.class)
                    .isEqualTo(26)
                    .path("updatePlayer.player.height")
                    .entity(Float.class)
                    .isEqualTo(180.5f)
                    .path("updatePlayer.player.weight")
                    .entity(Float.class)
                    .isEqualTo(80.0f);
        }
    }

    @Nested
    class DeletePlayer {

        private static final String USER_ID = "integ-player-delete";

        @Test
        void deletePlayer_removesPlayer() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = createPlayerAndGetId(tester, "age: 25");

            tester.document("""
                            mutation {
                              deletePlayer(input: { id: %s }) {
                                ... on DeletePlayerResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .path("deletePlayer.id")
                    .entity(String.class)
                    .isEqualTo(playerId);

            tester.document("""
                            query {
                              player(id: %s) {
                                id
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .errors()
                    .expect(error -> "NOT_FOUND".equals(error.getExtensions().get("classification")))
                    .verify()
                    .path("player")
                    .valueIsNull();
        }
    }

    @Nested
    class CurrentPlayer {

        private static final String USER_ID = "integ-player-current";

        @Test
        void currentPlayer_returnsAuthenticatedUsersPlayer() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = createPlayerAndGetId(tester, "age: 30, height: 175.0, weight: 70.0");

            tester.document("""
                            query {
                              currentPlayer {
                                id
                                age
                                height
                                weight
                              }
                            }
                            """)
                    .execute()
                    .path("currentPlayer.id")
                    .entity(String.class)
                    .isEqualTo(playerId)
                    .path("currentPlayer.age")
                    .entity(Integer.class)
                    .isEqualTo(30)
                    .path("currentPlayer.height")
                    .entity(Float.class)
                    .isEqualTo(175.0f)
                    .path("currentPlayer.weight")
                    .entity(Float.class)
                    .isEqualTo(70.0f);
        }
    }
}
