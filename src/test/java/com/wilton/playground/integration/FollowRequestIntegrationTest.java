package com.wilton.playground.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.graphql.test.tester.HttpGraphQlTester;
import org.springframework.jdbc.core.JdbcTemplate;

class FollowRequestIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    private String followPrivateUserAndGetRequestId(HttpGraphQlTester tester, Long targetUserId) {
        return tester.document("""
                        mutation {
                          followUser(input: { userId: %d }) {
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

    private void awaitEventPublicationsSettled() {
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(50))
                .until(() -> jdbcTemplate.queryForObject(
                                "SELECT count(*) FROM event_publication"
                                        + " WHERE completion_date IS NULL AND COALESCE(status, '') <> 'FAILED'",
                                Long.class)
                        == 0L);
    }

    private List<String> failedEventPublications() {
        return jdbcTemplate.queryForList(
                "SELECT event_type FROM event_publication WHERE status = 'FAILED'", String.class);
    }

    private List<String> notificationTypenames(HttpGraphQlTester tester) {
        return tester.document("""
                        query {
                          notifications(first: 10) {
                            edges { node { __typename } }
                          }
                        }
                        """)
                .execute()
                .path("notifications.edges[*].node.__typename")
                .entityList(String.class)
                .get();
    }

    @Nested
    class FollowPrivateUser {

        private static final String USER_A_SUB = "fr-fpv-user-a";
        private static final String USER_B_SUB = "fr-fpv-user-b";

        @Test
        void followPrivateUser_createsFollowRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);

            userA.document("""
                            query {
                              user(input: { id: %d }) {
                                viewerSentFollowRequest { id }
                                viewerFollowsUser
                              }
                            }
                            """.formatted(userBId))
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

        private static final String USER_A_SUB = "fr-apr-user-a";
        private static final String USER_B_SUB = "fr-apr-user-b";

        @Test
        void approveFollowRequest_createsFollow() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userAId = getCurrentUserId(userA);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);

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
                    .isEqualTo(String.valueOf(userAId))
                    .path("approveFollowRequest.follow.following.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userBId));

            userA.document("""
                            query {
                              user(input: { id: %d }) {
                                viewerFollowsUser
                                viewerSentFollowRequest { id }
                              }
                            }
                            """.formatted(userBId))
                    .execute()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(true)
                    .path("user.viewerSentFollowRequest")
                    .valueIsNull();
        }

        @Test
        void requestRemovedByABlock_sameBodyAsUnknownId() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userBId = getCurrentUserId(userB);
            setProfilePrivate(userB);
            String requestId = followPrivateUserAndGetRequestId(userA, userBId);
            userA.document("mutation { blockUser(input: { userId: %d }) { __typename } }".formatted(userBId))
                    .execute()
                    .path("blockUser.__typename")
                    .entity(String.class)
                    .isEqualTo("BlockUserResponse");
            String unknownId = String.valueOf(Long.MAX_VALUE);

            assertThat(approveBody(userB, requestId).equals(notFoundBody(requestId)))
                    .as("a request a block removed answers like an unknown one")
                    .isTrue();
            assertThat(approveBody(userB, unknownId).equals(notFoundBody(unknownId)))
                    .as("the unknown-request answer")
                    .isTrue();
        }

        private Map<String, Object> approveBody(HttpGraphQlTester tester, String requestId) {
            return tester.document("""
                            mutation {
                              approveFollowRequest(input: { requestId: "%s" }) {
                                __typename
                                ... on FollowRequestNotFoundError { message requestId }
                              }
                            }
                            """.formatted(requestId))
                    .execute()
                    .path("approveFollowRequest")
                    .entity(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .get();
        }

        private Map<String, Object> notFoundBody(String requestId) {
            return Map.of(
                    "__typename",
                    "FollowRequestNotFoundError",
                    "message",
                    ResourceNotFoundException.getErrorMessage("FollowRequest", "id", Long.parseLong(requestId)),
                    "requestId",
                    requestId);
        }
    }

    @Nested
    class DeclineFollowRequest {

        private static final String USER_A_SUB = "fr-dcl-user-a";
        private static final String USER_B_SUB = "fr-dcl-user-b";

        @Test
        void declineFollowRequest_deletesRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);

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

            userA.document("""
                            query {
                              user(input: { id: %d }) {
                                viewerSentFollowRequest { id }
                                viewerFollowsUser
                              }
                            }
                            """.formatted(userBId))
                    .execute()
                    .path("user.viewerSentFollowRequest")
                    .valueIsNull()
                    .path("user.viewerFollowsUser")
                    .entity(Boolean.class)
                    .isEqualTo(false);

            followPrivateUserAndGetRequestId(userA, userBId);
        }
    }

    @Nested
    class CancelFollowRequest {

        private static final String USER_A_SUB = "fr-cnc-user-a";
        private static final String USER_B_SUB = "fr-cnc-user-b";

        @Test
        void cancelFollowRequest_deletesRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);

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

            userA.document("""
                            query {
                              user(input: { id: %d }) {
                                viewerSentFollowRequest { id }
                              }
                            }
                            """.formatted(userBId))
                    .execute()
                    .path("user.viewerSentFollowRequest")
                    .valueIsNull();

            followPrivateUserAndGetRequestId(userA, userBId);
        }

        @Test
        void cancelFollowRequest_removesTargetsUnreadNotification() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);
            awaitEventPublicationsSettled();
            assertThat(notificationTypenames(userB)).containsExactly("FollowRequestReceivedNotification");

            userA.document("""
                            mutation {
                              cancelFollowRequest(input: { requestId: "%s" }) { __typename }
                            }
                            """.formatted(requestId))
                    .execute()
                    .path("cancelFollowRequest.__typename")
                    .entity(String.class)
                    .isEqualTo("CancelFollowRequestResponse");
            awaitEventPublicationsSettled();

            assertThat(notificationTypenames(userB)).isEmpty();
            assertThat(failedEventPublications()).isEmpty();
        }
    }

    @Nested
    class BlockWithPendingRequest {

        private static final String USER_A_SUB = "fr-blk-user-a";
        private static final String USER_B_SUB = "fr-blk-user-b";

        @Test
        void blockUserWithPendingRequest_deletesRequest() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userAId = getCurrentUserId(userA);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            followPrivateUserAndGetRequestId(userA, userBId);

            userB.document("""
                            mutation {
                              blockUser(input: { userId: %d }) {
                                ... on BlockUserResponse {
                                  userId
                                }
                              }
                            }
                            """.formatted(userAId))
                    .execute()
                    .path("blockUser.userId")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userAId));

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

        private static final String USER_A_SUB = "fr-p2p-user-a";
        private static final String USER_B_SUB = "fr-p2p-user-b";
        private static final String USER_C_SUB = "fr-p2p-user-c";

        @Test
        void privateToPublic_bulkApprovesAllRequests() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            HttpGraphQlTester userC = authenticatedTester(USER_C_SUB);
            provisionUser(userA);
            provisionUser(userB);
            provisionUser(userC);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            followPrivateUserAndGetRequestId(userA, userBId);
            followPrivateUserAndGetRequestId(userC, userBId);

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

            setProfilePublic(userB);

            Awaitility.await()
                    .atMost(Duration.ofSeconds(5))
                    .pollInterval(Duration.ofMillis(200))
                    .untilAsserted(() -> {
                        userA.document("""
                                        query {
                                          user(input: { id: %d }) {
                                            viewerFollowsUser
                                            viewerSentFollowRequest { id }
                                          }
                                        }
                                        """.formatted(userBId))
                                .execute()
                                .path("user.viewerFollowsUser")
                                .entity(Boolean.class)
                                .isEqualTo(true)
                                .path("user.viewerSentFollowRequest")
                                .valueIsNull();

                        userC.document("""
                                        query {
                                          user(input: { id: %d }) {
                                            viewerFollowsUser
                                            viewerSentFollowRequest { id }
                                          }
                                        }
                                        """.formatted(userBId))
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

        private static final String USER_A_SUB = "fr-qry-user-a";
        private static final String USER_B_SUB = "fr-qry-user-b";

        @Test
        void followRequestsQuery_incoming() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB);
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB);
            provisionUser(userA);
            provisionUser(userB);
            Long userAId = getCurrentUserId(userA);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);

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
                    .isEqualTo(String.valueOf(userAId))
                    .path("followRequests.edges[0].node.target.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userBId));
        }

        @Test
        void followRequestsQuery_outgoing() {
            HttpGraphQlTester userA = authenticatedTester(USER_A_SUB + "-out");
            HttpGraphQlTester userB = authenticatedTester(USER_B_SUB + "-out");
            provisionUser(userA);
            provisionUser(userB);
            Long userAId = getCurrentUserId(userA);
            Long userBId = getCurrentUserId(userB);

            setProfilePrivate(userB);

            String requestId = followPrivateUserAndGetRequestId(userA, userBId);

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
                    .isEqualTo(String.valueOf(userAId))
                    .path("followRequests.edges[0].node.target.id")
                    .entity(String.class)
                    .isEqualTo(String.valueOf(userBId));
        }
    }
}
