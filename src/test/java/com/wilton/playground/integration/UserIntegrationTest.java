package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class UserIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class MeQuery {

        private static final String USER_ID = "user-me-test";

        @Test
        void me_returnsCurrentUser() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID, "testuser123");
            Long internalId = getCurrentUserId(tester);

            tester.document("""
                            query {
                              me {
                                id
                                username
                                firstName
                                lastName
                                email
                              }
                            }
                            """)
                    .execute()
                    .path("me.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(internalId))
                    .path("me.username")
                    .entity(String.class)
                    .isEqualTo("testuser123")
                    .path("me.email")
                    .entity(String.class)
                    .isEqualTo("testuser123@test.example.com")
                    .path("me.firstName")
                    .entity(String.class)
                    .isEqualTo("Test")
                    .path("me.lastName")
                    .entity(String.class)
                    .isEqualTo("User");
        }
    }

    @Nested
    class UserQuery {

        private static final String USER1_ID = "user-query-user1";
        private static final String USER2_ID = "user-query-user2";

        @Test
        void user_byId_returnsUser() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID, "janesmith");
            provisionUser(user2);
            Long user2InternalId = getCurrentUserId(user2);

            user1.document("""
                            query {
                              user(input: { id: "%s" }) {
                                id
                                username
                                firstName
                              }
                            }
                            """.formatted(user2InternalId))
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user2InternalId))
                    .path("user.username")
                    .entity(String.class)
                    .isEqualTo("janesmith");
        }

        @Test
        void user_byUsername_returnsUser() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-un");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-un", "uniquename");
            provisionUser(user2);
            Long user2InternalId = getCurrentUserId(user2);

            user1.document("""
                            query {
                              user(input: { username: "uniquename" }) {
                                id
                                username
                              }
                            }
                            """)
                    .execute()
                    .path("user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(user2InternalId))
                    .path("user.username")
                    .entity(String.class)
                    .isEqualTo("uniquename");
        }
    }

    @Nested
    class UpdateUser {

        private static final String USER_ID = "user-update-test";

        @Test
        void updateUser_changesBiography() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            provisionUser(tester);

            tester.document("""
                            mutation {
                              updateUser(input: { biography: "Hello world" }) {
                                ... on UpdateUserResponse {
                                  user {
                                    biography
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUser.user.biography")
                    .entity(String.class)
                    .isEqualTo("Hello world");
        }

        @Test
        void updateUser_changesDisplayName() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID + "-dn", "origname");
            provisionUser(tester);

            tester.document("""
                            mutation {
                              updateUser(input: { displayName: "New Display Name" }) {
                                ... on UpdateUserResponse {
                                  user {
                                    displayName
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("updateUser.user.displayName")
                    .entity(String.class)
                    .isEqualTo("New Display Name");
        }
    }

    @Nested
    class SearchUsers {

        private static final String USER1_ID = "user-search-user1";
        private static final String USER2_ID = "user-search-user2";

        @Test
        void searchUsers_findsByUsername() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID, "searchalpha");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID, "searchbeta");
            provisionUser(user1);
            provisionUser(user2);

            user1.document("""
                            query {
                              searchUsers(input: { query: "searchb" }, first: 10) {
                                edges { node { id username } }
                              }
                            }
                            """)
                    .execute()
                    .path("searchUsers.edges[0].node.username")
                    .entity(String.class)
                    .isEqualTo("searchbeta");
        }
    }

    @Nested
    class UserPlayerBatchMapping {

        private static final String USER_ID = "user-player-batch";

        @Test
        void user_player_resolvesCorrectly() {
            HttpGraphQlTester tester = authenticatedTester(USER_ID);
            Long internalId = getCurrentUserId(tester);

            // Query me.player to test the batch mapping (player is auto-created)
            tester.document("""
                            query {
                              me {
                                id
                                player {
                                  id
                                  user {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("me.player.id")
                    .hasValue()
                    .path("me.player.user.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(internalId));
        }
    }
}
