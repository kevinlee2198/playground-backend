package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameInvitationGraphQLDto;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.notification.controller.dto.FriendRequestAcceptedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FriendRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsResponseGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContext;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController {
    private final NotificationService notificationService;
    private final PlaygroundUserService playgroundUserService;
    private final GameService gameService;
    private final GameMetadataService gameMetadataService;
    private final GameInvitationService gameInvitationService;
    private final ConversionService conversionService;

    @Autowired
    public NotificationController(
            NotificationService notificationService,
            PlaygroundUserService playgroundUserService,
            GameService gameService,
            GameMetadataService gameMetadataService,
            GameInvitationService gameInvitationService,
            ConversionService conversionService) {
        this.notificationService = notificationService;
        this.playgroundUserService = playgroundUserService;
        this.gameService = gameService;
        this.gameMetadataService = gameMetadataService;
        this.gameInvitationService = gameInvitationService;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<NotificationGraphQLDto> notifications(
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Sort sort = Sort.by("createdDate").descending();
        ScrollPosition position = GraphQLScrollUtil.defaultScrollPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<Notification> notifications = notificationService.getNotifications(
                new Scrollable(position, limit, sort), principal, blockedUserContext);
        return notifications.map(notification -> conversionService.convert(notification, NotificationGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object readNotifications(
            @Argument ReadNotificationsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        List<Notification> notifications = notificationService.readNotifications(input.ids(), principal);
        return new ReadNotificationsResponseGraphQLDto(notifications.stream()
                .map(notification -> conversionService.convert(notification, NotificationGraphQLDto.class))
                .toList());
    }

    @BatchMapping(typeName = "FriendRequestReceivedNotification", field = "sender")
    public Map<FriendRequestReceivedNotificationGraphQLDto, UserGraphQLDto> sender(
            List<FriendRequestReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> senderIds = notifications.stream()
                .map(FriendRequestReceivedNotificationGraphQLDto::getSenderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<FriendRequestReceivedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<String, List<FriendRequestReceivedNotificationGraphQLDto>> notificationBySenderId = new HashMap<>();
        for (FriendRequestReceivedNotificationGraphQLDto notification : notifications) {
            if (notification.getSenderId() != null) {
                notificationBySenderId
                        .computeIfAbsent(notification.getSenderId(), unused -> new ArrayList<>())
                        .add(notification);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(senderIds, new Scrollable(position, limit, sort), principal);
            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<FriendRequestReceivedNotificationGraphQLDto> sources = notificationBySenderId.get(user.getId());
                if (sources != null) {
                    sources.forEach(notification -> response.put(notification, userGraphQLDto));
                }
            }
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "FriendRequestAcceptedNotification", field = "accepter")
    public Map<FriendRequestAcceptedNotificationGraphQLDto, UserGraphQLDto> accepter(
            List<FriendRequestAcceptedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> accepterIds = notifications.stream()
                .map(FriendRequestAcceptedNotificationGraphQLDto::getAccepterId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<FriendRequestAcceptedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<String, List<FriendRequestAcceptedNotificationGraphQLDto>> notificationByAccepterId = new HashMap<>();
        for (FriendRequestAcceptedNotificationGraphQLDto notification : notifications) {
            if (notification.getAccepterId() != null) {
                notificationByAccepterId
                        .computeIfAbsent(notification.getAccepterId(), unused -> new ArrayList<>())
                        .add(notification);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(accepterIds, new Scrollable(position, limit, sort), principal);
            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<FriendRequestAcceptedNotificationGraphQLDto> sources = notificationByAccepterId.get(user.getId());
                if (sources != null) {
                    sources.forEach(notification -> response.put(notification, userGraphQLDto));
                }
            }
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "GameStartedNotification", field = "game")
    public Map<GameStartedNotificationGraphQLDto, GameGraphQLDto> game(
            List<GameStartedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = notifications.stream()
                .map(GameStartedNotificationGraphQLDto::getGameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<GameStartedNotificationGraphQLDto, GameGraphQLDto> response = new HashMap<>();
        Map<Long, List<GameStartedNotificationGraphQLDto>> notificationByGameId = new HashMap<>();
        for (GameStartedNotificationGraphQLDto notification : notifications) {
            if (notification.getGameId() != null) {
                notificationByGameId
                        .computeIfAbsent(notification.getGameId(), unused -> new ArrayList<>())
                        .add(notification);
            }
        }

        boolean hasNext;
        do {
            Window<Game> window =
                    gameService.getGames(gameIds, new Scrollable(position, limit, sort), principal, blockedUserContext);
            for (Game game : window) {
                GameGraphQLDto gameGraphQLDto = conversionService.convert(game, GameGraphQLDto.class);
                gameGraphQLDto.setParticipationType(
                        gameMetadataService.getGameMetadata(game).getParticipationType());
                List<GameStartedNotificationGraphQLDto> sources = notificationByGameId.get(game.getId());
                if (sources != null) {
                    sources.forEach(notification -> response.put(notification, gameGraphQLDto));
                }
            }
            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "GameInvitationReceivedNotification", field = "inviter")
    public Map<GameInvitationReceivedNotificationGraphQLDto, UserGraphQLDto> gameInvitationInviter(
            List<GameInvitationReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> inviterIds = notifications.stream()
                .map(GameInvitationReceivedNotificationGraphQLDto::getInviterId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!inviterIds.isEmpty()) {
            var scrollable = Scrollable.ofSize(inviterIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(inviterIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<GameInvitationReceivedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (GameInvitationReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, userCache.get(notification.getInviterId()));
        }
        return response;
    }

    @BatchMapping(typeName = "GameInvitationReceivedNotification", field = "game")
    public Map<GameInvitationReceivedNotificationGraphQLDto, GameGraphQLDto> gameInvitationGame(
            List<GameInvitationReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = notifications.stream()
                .map(GameInvitationReceivedNotificationGraphQLDto::getGameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameCache = new HashMap<>();
        if (!gameIds.isEmpty()) {
            var scrollable = Scrollable.ofSize(gameIds.size());
            gameService
                    .getGames(gameIds, scrollable, principal, blockedUserContext)
                    .getContent()
                    .forEach(g -> {
                        GameGraphQLDto dto = conversionService.convert(g, GameGraphQLDto.class);
                        dto.setParticipationType(
                                gameMetadataService.getGameMetadata(g).getParticipationType());
                        gameCache.put(g.getId(), dto);
                    });
        }

        Map<GameInvitationReceivedNotificationGraphQLDto, GameGraphQLDto> response = new HashMap<>();
        for (GameInvitationReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, gameCache.get(notification.getGameId()));
        }
        return response;
    }

    @BatchMapping(typeName = "GameInvitationReceivedNotification", field = "invitation")
    public Map<GameInvitationReceivedNotificationGraphQLDto, GameInvitationGraphQLDto> gameInvitationInvitation(
            List<GameInvitationReceivedNotificationGraphQLDto> notifications) {
        Set<Long> invitationIds = notifications.stream()
                .map(GameInvitationReceivedNotificationGraphQLDto::getInvitationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, GameInvitationGraphQLDto> invitationCache = new HashMap<>();
        if (!invitationIds.isEmpty()) {
            List<GameInvitation> invitations = gameInvitationService.getInvitationsByIds(invitationIds);
            for (GameInvitation invitation : invitations) {
                invitationCache.put(
                        invitation.getId(), conversionService.convert(invitation, GameInvitationGraphQLDto.class));
            }
        }

        Map<GameInvitationReceivedNotificationGraphQLDto, GameInvitationGraphQLDto> response = new HashMap<>();
        for (GameInvitationReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, invitationCache.get(notification.getInvitationId()));
        }
        return response;
    }
}
