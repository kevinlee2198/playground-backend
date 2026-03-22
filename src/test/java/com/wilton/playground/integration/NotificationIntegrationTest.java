package com.wilton.playground.integration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.test.tester.HttpGraphQlTester;

class NotificationIntegrationTest extends AbstractIntegrationTest {

    @Nested
    class FriendRequestNotification {

        private static final String USER1_ID = "notif-fr-user1";
        private static final String USER2_ID = "notif-fr-user2";

        @Test
        void sendFriendRequest_createsNotificationForAddressee() {
            HttpGraphQlTester user1 = authenticatedTester(USER1_ID);
            HttpGraphQlTester user2 = authenticatedTester(USER2_ID);
            provisionUser(user2);

            // user1 sends friend request to user2 — creates notification synchronously
            user1.document("""
                            mutation {
                              sendFriendRequest(input: { userId: "%s" }) {
                                ... on SendFriendRequestResponse {
                                  friendship { status }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("sendFriendRequest.friendship.status")
                    .entity(String.class)
                    .isEqualTo("PENDING");

            awaitNotificationCount(user2, 1);

            // user2 should have a FriendRequestReceivedNotification
            user2.document("""
                            query {
                              notifications(first: 10) {
                                edges {
                                  node {
                                    __typename
                                    isRead
                                    ... on FriendRequestReceivedNotification {
                                      sender { id }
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
                    .isEqualTo("FriendRequestReceivedNotification")
                    .path("notifications.edges[0].node.isRead")
                    .entity(Boolean.class)
                    .isEqualTo(false)
                    .path("notifications.edges[0].node.sender.id")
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

            // Create a notification via friend request
            user1.document("""
                            mutation {
                              sendFriendRequest(input: { userId: "%s" }) {
                                ... on SendFriendRequestResponse {
                                  friendship { status }
                                }
                              }
                            }
                            """.formatted(USER2_ID))
                    .execute()
                    .path("sendFriendRequest.friendship.status")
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
