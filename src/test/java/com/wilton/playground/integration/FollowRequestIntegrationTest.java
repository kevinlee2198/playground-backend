package com.wilton.playground.integration;

import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class FollowRequestIntegrationTest extends AbstractIntegrationTest {

    private void setProfilePrivate(HttpGraphQlTester tester) {
        tester.document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: PRIVATE }) {
                            ... on UpdateUserPreferencesResponse {
                              preferences { profileVisibility }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo("PRIVATE");
    }

    private void setProfilePublic(HttpGraphQlTester tester) {
        tester.document("""
                        mutation {
                          updateUserPreferences(input: { profileVisibility: PUBLIC }) {
                            ... on UpdateUserPreferencesResponse {
                              preferences { profileVisibility }
                            }
                          }
                        }
                        """)
                .execute()
                .path("updateUserPreferences.preferences.profileVisibility")
                .entity(String.class)
                .isEqualTo("PUBLIC");
    }

    private String followPrivateUserAndGetRequestId(HttpGraphQlTester tester, String targetUserId) {
        return tester.document("""
                        mutation {
                          followUser(input: { userId: "%s" }) {
                            __typename
                            ... on FollowRequestSentResponse {
                              followRequest { id }
                            }
                          }
                        }
                        """.formatted(targetUserId))
                .execute()
                .path("followUser.__typename")
                .entity(String.class)
                .isEqualTo("FollowRequestSentResponse")
                .path("followUser.followRequest.id")
                .entity(String.class)
                .get();
    }

    @Nested
    class FollowPrivateUser {

        private static final String USER_A_ID = "fr-fpv-user-a";
        private static final String USER_B_ID = "fr-fpv-user-b";

        @Test
        void followPrivateUser_createsFollowRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            // user-a follows user-b → should get FollowRequestSentResponse
            String requestId = followPrivateUserAndGetRequestId(userA, USER_B_ID);

            // Verify viewerSentFollowRequest is set on user-b's profile (from user-a's perspective)
            userA.document("""
                            query {
                              user(input: { id: "%s" }) {
                                viewerSentFollowRequest { id }
                                viewerFollowsUser
                              }
                            }
                            """.formatted(USER_B_ID))
                    .execute()
                    .path("user.viewerSentFollowRequest.id")
                    .entity(String.class)
                    .isEqualTo(requestId)
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(false);
        }
    }

    @Nested
    class ApproveFollowRequest {

        private static final String USER_A_ID = "fr-apr-user-a";
        private static final String USER_B_ID = "fr-apr-user-b";

        @Test
        void approveFollowRequest_createsFollow() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, USER_B_ID);

            // user-b approves the request
            userB.document("""
                            mutation {
                              approveFollowRequest(input: { requestId: "%s" }) {
                                __typename
                                ... on ApproveFollowRequestResponse {
                                  follow {
                                    follower { id }
                                    following { id }
                                  }
                                }
                              }
                            }
                            """.formatted(requestId))
                    .execute()
                    .path("approveFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("ApproveFollowRequestResponse")
                    .path("approveFollowRequest.follow.follower.id")
                    .entity(String.class)
                    .isEqualTo(USER_A_ID)
                    .path("approveFollowRequest.follow.following.id")
                    .entity(String.class)
                    .isEqualTo(USER_B_ID);

            // Verify user-a now follows user-b
            userA.document("""
                            query {
                              user(input: { id: "%s" }) {
                                viewerFollowsUser
                                viewerSentFollowRequest { id }
                              }
                            }
                            """.formatted(USER_B_ID))
                    .execute()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("user.viewerSentFollowRequest")
                    .valueIsNull();
        }
    }

    @Nested
    class DeclineFollowRequest {

        private static final String USER_A_ID = "fr-dcl-user-a";
        private static final String USER_B_ID = "fr-dcl-user-b";

        @Test
        void declineFollowRequest_deletesRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, USER_B_ID);

            // user-b declines the request
            userB.document("""
                            mutation {
                              declineFollowRequest(input: { requestId: "%s" }) {
                                __typename
                                ... on DeclineFollowRequestResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(requestId))
                    .execute()
                    .path("declineFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("DeclineFollowRequestResponse")
                    .path("declineFollowRequest.id")
                    .entity(String.class)
                    .isEqualTo(requestId);

            // user-a should have no pending request and can re-request
            userA.document("""
                            query {
                              user(input: { id: "%s" }) {
                                viewerSentFollowRequest { id }
                                viewerFollowsUser
                              }
                            }
                            """.formatted(USER_B_ID))
                    .execute()
                    .path("user.viewerSentFollowRequest")
                    .valueIsNull()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(false);

            // user-a can re-send a follow request
            followPrivateUserAndGetRequestId(userA, USER_B_ID);
        }
    }

    @Nested
    class CancelFollowRequest {

        private static final String USER_A_ID = "fr-cnc-user-a";
        private static final String USER_B_ID = "fr-cnc-user-b";

        @Test
        void cancelFollowRequest_deletesRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, USER_B_ID);

            // user-a cancels their own request
            userA.document("""
                            mutation {
                              cancelFollowRequest(input: { requestId: "%s" }) {
                                __typename
                                ... on CancelFollowRequestResponse {
                                  id
                                }
                              }
                            }
                            """.formatted(requestId))
                    .execute()
                    .path("cancelFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelFollowRequestResponse")
                    .path("cancelFollowRequest.id")
                    .entity(String.class)
                    .isEqualTo(requestId);

            // No pending request should exist; user-a can re-request
            userA.document("""
                            query {
                              user(input: { id: "%s" }) {
                                viewerSentFollowRequest { id }
                              }
                            }
                            """.formatted(USER_B_ID))
                    .execute()
                    .path("user.viewerSentFollowRequest")
                    .valueIsNull();

            // user-a can re-send a follow request
            followPrivateUserAndGetRequestId(userA, USER_B_ID);
        }
    }

    @Nested
    class BlockWithPendingRequest {

        private static final String USER_A_ID = "fr-blk-user-a";
        private static final String USER_B_ID = "fr-blk-user-b";

        @Test
        void blockUserWithPendingRequest_deletesRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            followPrivateUserAndGetRequestId(userA, USER_B_ID);

            // user-b blocks user-a — should remove the pending request
            userB.document("""
                            mutation {
                              blockUser(input: { userId: "%s" }) {
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(USER_A_ID))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(USER_A_ID);

            // user-b's incoming follow requests should be empty
            userB.document("""
                            query {
                              followRequests(direction: INCOMING, first: 10) {
                                edges { node { id } }
                              }
                            }
                            """)
                    .execute()
                    .path("followRequests.edges")
                    .entityList(Object.class)
                    .hasSize(0);
        }
    }

    @Nested
    class PrivateToPublic {

        private static final String USER_A_ID = "fr-p2p-user-a";
        private static final String USER_B_ID = "fr-p2p-user-b";
        private static final String USER_C_ID = "fr-p2p-user-c";

        @Test
        void privateToPublic_bulkApprovesAllRequests() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            HttpGraphQlTester userC = authenticatedTester(USER_C_ID);
            provisionUser(userA);
            provisionUser(userB);
            provisionUser(userC);

            setProfilePrivate(userB);

            // user-a and user-c both follow user-b → 2 pending requests
            followPrivateUserAndGetRequestId(userA, USER_B_ID);
            followPrivateUserAndGetRequestId(userC, USER_B_ID);

            // Verify 2 incoming requests
            userB.document("""
                            query {
                              followRequests(direction: INCOMING, first: 10) {
                                edges { node { id } }
                              }
                            }
                            """)
                    .execute()
                    .path("followRequests.edges")
                    .entityList(Object.class)
                    .hasSize(2);

            // user-b switches to PUBLIC → should bulk-approve all pending requests (async)
            setProfilePublic(userB);

            // Bulk approve runs via @ApplicationModuleListener (async) — poll until complete
            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        userA.document("""
                                        query {
                                          user(input: { id: "%s" }) {
                                            viewerFollowsUser
                                            viewerSentFollowRequest { id }
                                          }
                                        }
                                        """.formatted(USER_B_ID))
                                .execute()
                                .path("user.viewerFollowsUser")
                                .entity(Boolean.class)
                                .isEqualTo(true)
                                .path("user.viewerSentFollowRequest")
                                .valueIsNull();

                        userC.document("""
                                        query {
                                          user(input: { id: "%s" }) {
                                            viewerFollowsUser
                                            viewerSentFollowRequest { id }
                                          }
                                        }
                                        """.formatted(USER_B_ID))
                                .execute()
                                .path("user.viewerFollowsUser")
                                .entity(Boolean.class)
                                .isEqualTo(true)
                                .path("user.viewerSentFollowRequest")
                                .valueIsNull();

                        userB.document("""
                                        query {
                                          followRequests(direction: INCOMING, first: 10) {
                                            edges { node { id } }
                                          }
                                        }
                                        """)
                                .execute()
                                .path("followRequests.edges")
                                .entityList(Object.class)
                                .hasSize(0);
                    });
        }
    }

    @Nested
    class FollowRequestsQuery {

        private static final String USER_A_ID = "fr-qry-user-a";
        private static final String USER_B_ID = "fr-qry-user-b";

        @Test
        void followRequestsQuery_incoming() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID);
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID);
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, USER_B_ID);

            // user-b queries INCOMING follow requests
            userB.document("""
                            query {
                              followRequests(direction: INCOMING, first: 10) {
                                edges {
                                  node {
                                    id
                                    requester { id }
                                    target { id }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followRequests.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("followRequests.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(requestId)
                    .path("followRequests.edges[0].node.requester.id")
                    .entity(String.class)
                    .isEqualTo(USER_A_ID)
                    .path("followRequests.edges[0].node.target.id")
                    .entity(String.class)
                    .isEqualTo(USER_B_ID);
        }

        @Test
        void followRequestsQuery_outgoing() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_ID + "-out");
            HttpGraphQlTester userB = authenticatedTester(USER_B_ID + "-out");
            provisionUser(userA);
            provisionUser(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, USER_B_ID + "-out");

            // user-a queries OUTGOING follow requests
            userA.document("""
                            query {
                              followRequests(direction: OUTGOING, first: 10) {
                                edges {
                                  node {
                                    id
                                    requester { id }
                                    target { id }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("followRequests.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("followRequests.edges[0].node.id")
                    .entity(String.class)
                    .isEqualTo(requestId)
                    .path("followRequests.edges[0].node.requester.id")
                    .entity(String.class)
                    .isEqualTo(USER_A_ID + "-out")
                    .path("followRequests.edges[0].node.target.id")
                    .entity(String.class)
                    .isEqualTo(USER_B_ID + "-out");
        }
    }
}
