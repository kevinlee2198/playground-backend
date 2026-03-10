package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.notification.controller.dto.FriendRequestAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FriendRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsResponseGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(NotificationController.class)
class NotificationControllerGraphQlTest extends AbstractGraphQlTest {

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameMetadataService gameMetadataService;

    @MockitoBean
    private ConversionService conversionService;

    @BeforeEach
    void setUp() {
        setAuthentication(createPrincipal("user-1"));
    }

    // =========================================================================
    // Query: notifications
    // =========================================================================

    @Test
    void notifications_returnsPaginatedResults() {
        Notification notification1 = new Notification();
        notification1.setId(1L);

        Notification notification2 = new Notification();
        notification2.setId(2L);

        Notification notification3 = new Notification();
        notification3.setId(3L);

        FriendRequestReceivedNotificationGraphQLDto dto1 = new FriendRequestReceivedNotificationGraphQLDto();
        dto1.setId(1L);
        dto1.setRead(false);

        FriendRequestAcceptedNotificationGraphQLDto dto2 = new FriendRequestAcceptedNotificationGraphQLDto();
        dto2.setId(2L);
        dto2.setRead(true);

        GameStartedNotificationGraphQLDto dto3 = new GameStartedNotificationGraphQLDto();
        dto3.setId(3L);
        dto3.setRead(false);

        Window<Notification> notificationWindow =
                Window.from(List.of(notification1, notification2, notification3), ScrollPosition::offset, false);

        when(notificationService.getNotifications(any(), any())).thenReturn(notificationWindow);
        when(conversionService.convert(eq(notification1), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(eq(notification2), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto2);
        when(conversionService.convert(eq(notification3), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto3);

        graphQlTester
                .document(
                        """
                        query {
                          notifications(first: 10) {
                            edges {
                              node {
                                ... on FriendRequestReceivedNotification {
                                  id
                                  isRead
                                }
                                ... on FriendRequestAcceptedNotification {
                                  id
                                  isRead
                                }
                                ... on GameStartedNotification {
                                  id
                                  isRead
                                }
                              }
                            }
                            pageInfo {
                              hasNextPage
                              hasPreviousPage
                            }
                          }
                        }
                        """)
                .execute()
                .path("notifications.edges[0].node.id")
                .entity(String.class)
                .isEqualTo("1")
                .path("notifications.edges[0].node.isRead")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("notifications.edges[1].node.id")
                .entity(String.class)
                .isEqualTo("2")
                .path("notifications.edges[1].node.isRead")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("notifications.edges[2].node.id")
                .entity(String.class)
                .isEqualTo("3")
                .path("notifications.edges[2].node.isRead")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("notifications.pageInfo.hasNextPage")
                .entity(Boolean.class)
                .isEqualTo(false)
                .path("notifications.pageInfo.hasPreviousPage")
                .entity(Boolean.class)
                .isEqualTo(false);
    }

    // =========================================================================
    // Mutation: readNotifications
    // =========================================================================

    @Test
    void readNotifications_returnsResponse() {
        Notification notification1 = new Notification();
        notification1.setId(1L);
        notification1.setRead(true);

        Notification notification2 = new Notification();
        notification2.setId(2L);
        notification2.setRead(true);

        FriendRequestReceivedNotificationGraphQLDto dto1 = new FriendRequestReceivedNotificationGraphQLDto();
        dto1.setId(1L);
        dto1.setRead(true);

        FriendRequestReceivedNotificationGraphQLDto dto2 = new FriendRequestReceivedNotificationGraphQLDto();
        dto2.setId(2L);
        dto2.setRead(true);

        ReadNotificationsResponseGraphQLDto response = new ReadNotificationsResponseGraphQLDto();
        response.setNotifications(List.of(dto1, dto2));

        when(notificationService.readNotifications(any(), any())).thenReturn(List.of(notification1, notification2));
        when(conversionService.convert(eq(notification1), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(eq(notification2), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto2);

        graphQlTester
                .document(
                        """
                        mutation {
                          readNotifications(input: { ids: [1, 2] }) {
                            ... on ReadNotificationsResponse {
                              notifications {
                                ... on FriendRequestReceivedNotification {
                                  id
                                  isRead
                                }
                              }
                            }
                            ... on NotificationNotFoundError {
                              message
                            }
                          }
                        }
                        """)
                .execute()
                .path("readNotifications.notifications[0].id")
                .entity(String.class)
                .isEqualTo("1")
                .path("readNotifications.notifications[0].isRead")
                .entity(Boolean.class)
                .isEqualTo(true)
                .path("readNotifications.notifications[1].id")
                .entity(String.class)
                .isEqualTo("2")
                .path("readNotifications.notifications[1].isRead")
                .entity(Boolean.class)
                .isEqualTo(true);
    }
}
