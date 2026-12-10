package com.wilton.playground.notification.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.graphql.AbstractGraphQlTest;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.graphql.test.autoconfigure.GraphQlTest;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(NotificationController.class)
class NotificationControllerGraphQlTest extends AbstractGraphQlTest {

    private static final String ADDED_TO_GAME_QUERY = """
            query {
              notifications(first: 10) {
                edges {
                  node {
                    __typename
                    ... on AddedToGameNotification {
                      id
                      game { id }
                      addedBy { id }
                    }
                  }
                }
              }
            }
            """;

    @MockitoBean
    private NotificationService notificationService;

    @MockitoBean
    private PlaygroundUserService playgroundUserService;

    @MockitoBean
    private GameService gameService;

    @MockitoBean
    private GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @MockitoBean
    private GameInvitationService gameInvitationService;

    @MockitoBean
    private ConversionService conversionService;

    @MockitoBean
    private FollowRequestRepository followRequestRepository;

    @Test
    void notifications_returnsPaginatedResults() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Notification notification1 = new Notification();
        notification1.setId(1L);

        Notification notification2 = new Notification();
        notification2.setId(2L);

        Notification notification3 = new Notification();
        notification3.setId(3L);

        NewFollowerNotificationGraphQLDto dto1 = new NewFollowerNotificationGraphQLDto();
        dto1.setId(1L);
        dto1.setRead(false);

        NewFollowerNotificationGraphQLDto dto2 = new NewFollowerNotificationGraphQLDto();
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
                .document("""
                        query {
                          notifications(first: 10) {
                            edges {
                              node {
                                ... on NewFollowerNotification {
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

    @Test
    void readNotifications_returnsResponse() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Notification notification1 = new Notification();
        notification1.setId(1L);
        notification1.setRead(true);

        Notification notification2 = new Notification();
        notification2.setId(2L);
        notification2.setRead(true);

        NewFollowerNotificationGraphQLDto dto1 = new NewFollowerNotificationGraphQLDto();
        dto1.setId(1L);
        dto1.setRead(true);

        NewFollowerNotificationGraphQLDto dto2 = new NewFollowerNotificationGraphQLDto();
        dto2.setId(2L);
        dto2.setRead(true);

        when(notificationService.readNotifications(any(), any())).thenReturn(List.of(notification1, notification2));
        when(conversionService.convert(eq(notification1), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto1);
        when(conversionService.convert(eq(notification2), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto2);

        graphQlTester
                .document("""
                        mutation {
                          readNotifications(input: { ids: [1, 2] }) {
                            ... on ReadNotificationsResponse {
                              notifications {
                                ... on NewFollowerNotification {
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

    @Test
    void notifications_followRequestTypes_resolveToTheirConcreteTypes() {
        var principal = TestConstants.principal(1L);
        setAuthentication(principal);

        Notification received = new Notification();
        received.setId(1L);
        Notification approved = new Notification();
        approved.setId(2L);

        FollowRequestReceivedNotificationGraphQLDto receivedDto = new FollowRequestReceivedNotificationGraphQLDto();
        receivedDto.setId(1L);
        FollowRequestApprovedNotificationGraphQLDto approvedDto = new FollowRequestApprovedNotificationGraphQLDto();
        approvedDto.setId(2L);

        when(notificationService.getNotifications(any(), any()))
                .thenReturn(Window.from(List.of(received, approved), ScrollPosition::offset, false));
        when(conversionService.convert(eq(received), eq(NotificationGraphQLDto.class)))
                .thenReturn(receivedDto);
        when(conversionService.convert(eq(approved), eq(NotificationGraphQLDto.class)))
                .thenReturn(approvedDto);

        graphQlTester
                .document("""
                        query {
                          notifications(first: 10) {
                            edges { node { __typename id } }
                          }
                        }
                        """)
                .execute()
                .path("notifications.edges[0].node.__typename")
                .entity(String.class)
                .isEqualTo("FollowRequestReceivedNotification")
                .path("notifications.edges[1].node.__typename")
                .entity(String.class)
                .isEqualTo("FollowRequestApprovedNotification");
    }

    @Test
    void addedToGame_gameAndAddedBy_resolve() {
        setAuthentication(TestConstants.principal(1L));
        stubAddedToGameNotification();
        Game game = new Game();
        game.setId(30L);
        GameGraphQLDto gameDto = new GameGraphQLDto();
        gameDto.setId(30L);
        when(gameService.getGames(eq(Set.of(30L)), any(Scrollable.class), any(), any()))
                .thenReturn(Window.from(List.of(game), ScrollPosition::offset, false));
        when(gameGraphQLDtoFactory.createMap(List.of(game))).thenReturn(Map.of(30L, gameDto));
        PlaygroundUser adder = new PlaygroundUser();
        adder.setId(9L);
        UserGraphQLDto adderDto = new UserGraphQLDto();
        adderDto.setId(9L);
        when(playgroundUserService.getUsers(eq(Set.of(9L)), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(adder), ScrollPosition::offset, false));
        when(conversionService.convert(adder, UserGraphQLDto.class)).thenReturn(adderDto);

        graphQlTester
                .document(ADDED_TO_GAME_QUERY)
                .execute()
                .path("notifications.edges[0].node.__typename")
                .entity(String.class)
                .isEqualTo("AddedToGameNotification")
                .path("notifications.edges[0].node.game.id")
                .entity(String.class)
                .isEqualTo("30")
                .path("notifications.edges[0].node.addedBy.id")
                .entity(String.class)
                .isEqualTo("9");
    }

    @Test
    void addedToGame_unreadableGame_isNull() {
        setAuthentication(TestConstants.principal(1L));
        stubAddedToGameNotification();
        when(gameService.getGames(eq(Set.of(30L)), any(Scrollable.class), any(), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));
        when(gameGraphQLDtoFactory.createMap(List.of())).thenReturn(Map.of());
        when(playgroundUserService.getUsers(eq(Set.of(9L)), any(Scrollable.class), any()))
                .thenReturn(Window.from(List.of(), ScrollPosition::offset, false));

        graphQlTester
                .document(ADDED_TO_GAME_QUERY)
                .execute()
                .errors()
                .verify()
                .path("notifications.edges[0].node.__typename")
                .entity(String.class)
                .isEqualTo("AddedToGameNotification")
                .path("notifications.edges[0].node.game")
                .valueIsNull()
                .path("notifications.edges[0].node.addedBy")
                .valueIsNull();
    }

    private void stubAddedToGameNotification() {
        Notification notification = new Notification();
        notification.setId(4L);
        AddedToGameNotificationGraphQLDto dto = new AddedToGameNotificationGraphQLDto();
        dto.setId(4L);
        dto.setGameId(30L);
        dto.setActorId(9L);
        when(notificationService.getNotifications(any(), any()))
                .thenReturn(Window.from(List.of(notification), ScrollPosition::offset, false));
        when(conversionService.convert(eq(notification), eq(NotificationGraphQLDto.class)))
                .thenReturn(dto);
    }
}
