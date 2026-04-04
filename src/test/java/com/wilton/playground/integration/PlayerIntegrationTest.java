package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class PlayerIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class AutoCreation {

        private static final String USER_ID = "integ-player-auto";

        @Test
        void player_isAutoCreated_whenUserIsProvisioned() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            tester.document("""
                            query {
                              me {
                                player {
                                  id
                                  age
                                  height
                                  weight
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("me.player.id")
                    .hasValue()
                    .path("me.player.age")
                    .valueIsNull()
                    .path("me.player.height")
                    .valueIsNull()
                    .path("me.player.weight")
                    .valueIsNull();
        }
    }

    @Nested
    class UpdatePlayer {

        private static final String USER_ID = "integ-player-update";

        @Test
        void updatePlayer_setsPhysicalAttributes() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            tester.document("""
                            mutation {
                              updatePlayer(input: { age: 26, height: 180.5, weight: 80.0 }) {
                                ... on UpdatePlayerResponse {
                                  player {
                                    age
                                    height
                                    weight
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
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
    class QueryPlayerById {

        private static final String USER_ID = "integ-player-query";

        @Test
        void player_returnsPlayerById() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);

            String playerId = getPlayerIdForUser(tester);

            tester.document("""
                            query {
                              player(id: %s) {
                                id
                              }
                            }
                            """.formatted(playerId))
                    .execute()
                    .path("player.id")
                    .entity(String.class)
                    .isEqualTo(playerId);
        }
    }
}
