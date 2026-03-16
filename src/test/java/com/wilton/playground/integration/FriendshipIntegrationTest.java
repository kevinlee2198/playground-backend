package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FriendshipIntegrationTest extends AbstractIntegrationTest {

    private void sendFriendRequest(HttpGraphQlTester tester, String addresseeId) {
        tester.document("""
                        mutation {
                          sendFriendRequest(input: { userId: "%s" }) {
                            ... on SendFriendRequestResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """.formatted(addresseeId))
                .execute()
                .path("sendFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("PENDING");
    }

    private void acceptFriendRequest(HttpGraphQlTester tester, String requesterId) {
        tester.document("""
                        mutation {
                          acceptFriendRequest(input: { requesterId: "%s" }) {
                            ... on AcceptFriendRequestResponse {
                              friendship {
                                id
                                status
                              }
                            }
                          }
                        }
                        """.formatted(requesterId))
                .execute()
                .path("acceptFriendRequest.friendship.status")
                .entity(String.class)
                .isEqualTo("ACCEPTED");
    }

    @Nested
    class FriendshipLifecycle {

        private static final String USER1_ID = "friend-lifecycle-user1";
        private static final String USER2_ID = "friend-lifecycle-user2";

        @Test
        void sendAcceptUnfriend_fullCycle() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // Send friend request
            sendFriendRequest(user1, USER2_ID);

            // Accept
            acceptFriendRequest(user2, USER1_ID);

            // Verify friendship via query
            user1.document("""
                            query {
                              friendships(input: { status: ACCEPTED }) {
                                edges {
                                  node {
                                    status
                                    requester { id }
                                    addressee { id }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("friendships.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("friendships.edges[0].node.status")
                    .entity(String.class)
                    .isEqualTo("ACCEPTED");

            // Unfriend
            user1.document("""
                            mutation {
                              unfriend(input: { userId: "%s" }) {
                                ... on UnfriendResponse {
                                  friendship {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(USER2_ID)).execute().path("unfriend").hasValue();

            // Verify no accepted friendships remain
            user1.document("""
                            query {
                              friendships(input: { status: ACCEPTED }) {
                                edges {
                                  node {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("friendships.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void sendDecline_returnsDeclinedStatus() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-d");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-d");
            provisionUser(user2);

            sendFriendRequest(user1, USER2_ID + "-d");

            user2.document("""
                            mutation {
                              declineFriendRequest(input: { requesterId: "%s" }) {
                                ... on DeclineFriendRequestResponse {
                                  friendship {
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(USER1_ID + "-d"))
                    .execute()
                    .path("declineFriendRequest.friendship.status")
                    .entity(String.class)
                    .isEqualTo("DECLINED");
        }

        @Test
        void cancelFriendRequest_removesPendingRequest() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-c");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-c");
            provisionUser(user2);

            sendFriendRequest(user1, USER2_ID + "-c");

            user1.document("""
                            mutation {
                              cancelFriendRequest(input: { addresseeId: "%s" }) {
                                ... on CancelFriendRequestResponse {
                                  friendship {
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-c"))
                    .execute()
                    .path("cancelFriendRequest.friendship.status")
                    .entity(String.class)
                    .isEqualTo("PENDING");

            // Verify no pending friendships remain
            user1.document("""
                            query {
                              friendships(input: { status: PENDING }) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("friendships.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }

        @Test
        void sendFriendRequest_duplicate_isIdempotent() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-dup");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-dup");
            provisionUser(user2);

            sendFriendRequest(user1, USER2_ID + "-dup");

            // Second request returns existing friendship (idempotent)
            user1.document("""
                            mutation {
                              sendFriendRequest(input: { userId: "%s" }) {
                                ... on SendFriendRequestResponse {
                                  friendship {
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-dup"))
                    .execute()
                    .path("sendFriendRequest.friendship.status")
                    .entity(String.class)
                    .isEqualTo("PENDING");

            // Verify only one pending friendship exists (no duplicate created)
            user1.document("""
                            query {
                              friendships(input: { status: PENDING }) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("friendships.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void unfriend_self_returnsSelfActionError() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-self");

            user1.document("""
                            mutation {
                              unfriend(input: { userId: "%s" }) {
                                __typename
                                ... on SelfActionError {
                                  message
                                }
                              }
                            }
                            """.formatted(USER1_ID + "-self"))
                    .execute()
                    .path("unfriend.__typename")
                    .entity(String.class)
                    .isEqualTo("SelfActionError");
        }
    }

    @Nested
    class Blocking {

        private static final String USER1_ID = "friend-block-user1";
        private static final String USER2_ID = "friend-block-user2";

        @Test
        void blockUser_createsBlockedFriendship() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            user1.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse {
                                  friendship {
                                    status
                                  }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("blockUser.friendship.status")
                    .entity(String.class)
                    .isEqualTo("BLOCKED");

            // Verify block shows in friendships query
            user1.document("""
                            query {
                              friendships(input: { status: BLOCKED }) {
                                edges {
                                  node {
                                    status
                                    addressee { id }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("friendships.edges")
                    .entityList(Object.class)
                    .hasSize(1);
        }

        @Test
        void unblockUser_removesBlock() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID + "-ub");
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID + "-ub");
            provisionUser(user2);

            // Block
            user1.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse {
                                  friendship { status }
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-ub"))
                    .execute()
                    .path("blockUser.friendship.status")
                    .entity(String.class)
                    .isEqualTo("BLOCKED");

            // Unblock
            user1.document("""
                            mutation {
                              unblockUser(input: { userId: "%s" }) {
                                ... on UnblockUserResponse {
                                  friendship {
                                    id
                                  }
                                }
                              }
                            }
                            """.formatted(USER2_ID + "-ub"))
                    .execute()
                    .path("unblockUser")
                    .hasValue();

            // Verify no blocked friendships
            user1.document("""
                            query {
                              friendships(input: { status: BLOCKED }) {
                                edges {
                                  node { id }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("friendships.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }
}
