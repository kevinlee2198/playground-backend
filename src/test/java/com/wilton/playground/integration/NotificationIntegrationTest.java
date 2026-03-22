package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class NotificationIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class NewFollowerNotification {

        private static final String USER1_ID = "notif-fr-user1";
        private static final String USER2_ID = "notif-fr-user2";

        @Test
        void followUser_createsNewFollowerNotificationForFollowee() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // user1 follows user2 — creates a NewFollowerNotification for user2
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

            awaitNotificationCount(user2, 1);

            // user2 should have a NewFollowerNotification
            user2.document("""
                            query {
                              notifications(first: 10) {
                                edges {
                                  node {
                                    __typename
                                    isRead
                                    ... on NewFollowerNotification {
                                      follower { id }
                                    }
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges")
                    .entityList(Object.class)
                    .hasSize(1)
                    .path("notifications.edges[0].node.__typename")
                    .entity(String.class)
                    .isEqualTo("NewFollowerNotification")
                    .path("notifications.edges[0].node.isRead")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("notifications.edges[0].node.follower.id")
                    .entity(String.class)
                    .isEqualTo(USER1_ID);
        }
    }

    @Nested
    class ReadNotifications {

        private static final String USER1_ID = "notif-read-user1";
        private static final String USER2_ID = "notif-read-user2";

        @Test
        void readNotifications_marksAsRead() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // Create a notification via follow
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
                    .hasValue();

            awaitNotificationCount(user2, 1);

            // Get notification ID
            String notificationId = user2.document("""
                            query {
                              notifications(first: 1) {
                                edges {
                                  node {
                                    id
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges[0].node.id")
                    .entity(String.class)
                    .get();

            // Mark as read
            user2.document("""
                            mutation {
                              readNotifications(input: { ids: [%s] }) {
                                ... on ReadNotificationsResponse {
                                  notifications {
                                    id
                                    isRead
                                  }
                                }
                              }
                            }
                            """.formatted(notificationId))
                    .execute()
                    .path("readNotifications.notifications[0].isRead")
                    .entity(Boolean.class)
                    .isEqualTo(true);

            // Verify via query
            user2.document("""
                            query {
                              notifications(first: 1) {
                                edges {
                                  node {
                                    isRead
                                  }
                                }
                              }
                            }
                            """)
                    .execute()
                    .path("notifications.edges[0].node.isRead")
                    .entity(Boolean.class)
                    .isEqualTo(true);
        }
    }
}
