package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FeedIntegrationTest extends AbstractIntegrationTest {

    private void addIndividualParticipant(HttpGraphQlTester tester, String gameId, String playerId) {
        tester.document("""
                        mutation {
                          addGameParticipant(input: {
                            individual: { gameId: %s, playerId: %s }
                          }) {
                            ... on AddGameParticipantResponse {
                              participant { id }
                            }
                          }
                        }
                        """.formatted(gameId, playerId))
                .execute()
                .path("addGameParticipant")
                .hasValue();
    }

    @Nested
    class FollowingActivityFeed {

        private static final String USER1_ID = "feed-user1";
        private static final String USER2_ID = "feed-user2";
        private static final String USER3_ID = "feed-user3";

        @Test
        void showsFollowedUserGames() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // user1 follows user2 — only need one-way follow for feed
            user1.document("""
                            mutation {
                              followUser(input: { userId: "%s" }) {
                                ... on FollowUserResponse {
                                  user { id }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("followUser.user.id")
                    .entity(String.class)
                    .isEqualTo(USER2_ID);

            String playerId = getPlayerIdForUser(user2);
            String gameId = createTennisSinglesGameAndGetId(user2);
            addIndividualParticipant(user2, gameId, playerId);

            user1.document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges {
                                  node {
                                    id
                                    sportType
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followingActivityFeed.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void excludesNonFollowedUserGames() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-ex");
            HttpGraphQlTester user3 = authenticatedTester(USER3_ID + "-ex");
            provisionUser(user3);

            // user3 creates game and joins as participant — but user1 does NOT follow user3
            String playerId = getPlayerIdForUser(user3);
            String gameId = createTennisSinglesGameAndGetId(user3);
            addIndividualParticipant(user3, gameId, playerId);

            user1.document("""
                            query {
                              followingActivityFeed(first: 10) {
                                edges {
                                  node {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followingActivityFeed.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }
}
