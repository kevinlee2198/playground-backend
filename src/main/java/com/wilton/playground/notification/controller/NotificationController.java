package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameInvitationGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.notification.controller.dto.AddedToGameNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.AthleteCannotComeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameCancelledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameQuestionNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameReminderNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameRescheduledNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameResumedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GamesChangedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.PlaceFreeNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsResponseGraphQLDto;
import com.wilton.playground.notification.controller.dto.YourAnswerChangedNotificationGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRequestRepository;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class NotificationController {
    private final NotificationService notificationService;
    private final PlaygroundUserService playgroundUserService;
    private final GameService gameService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final GameInvitationService gameInvitationService;
    private final ConversionService conversionService;
    private final FollowRequestRepository followRequestRepository;

    @Autowired
    NotificationController(
            NotificationService notificationService,
            PlaygroundUserService playgroundUserService,
            GameService gameService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory,
            GameInvitationService gameInvitationService,
            ConversionService conversionService,
            FollowRequestRepository followRequestRepository) {
        this.notificationService = notificationService;
        this.playgroundUserService = playgroundUserService;
        this.gameService = gameService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
        this.gameInvitationService = gameInvitationService;
        this.conversionService = conversionService;
        this.followRequestRepository = followRequestRepository;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<NotificationGraphQLDto> notifications(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<Notification> notifications = notificationService.getNotifications(
                new Scrollable(position, limit, GraphQLScrollUtil.NEWEST_FIRST), principal);
        return notifications.map(notification -> conversionService.convert(notification, NotificationGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object readNotifications(
            @Argument ReadNotificationsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        notificationService.readNotifications(input.upTo(), principal);
        return new ReadNotificationsResponseGraphQLDto();
    }

    @SchemaMapping(typeName = "ReadNotificationsResponse", field = "unreadCount")
    public int unreadCount(@ContextValue PlaygroundPrincipal principal) {
        return notificationService.countUnread(principal);
    }

    @BatchMapping(typeName = "NewFollowerNotification", field = "follower")
    public Map<NewFollowerNotificationGraphQLDto, UserGraphQLDto> follower(
            List<NewFollowerNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> followerIds = notifications.stream()
                .map(NewFollowerNotificationGraphQLDto::getFollowerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<NewFollowerNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<Long, List<NewFollowerNotificationGraphQLDto>> notificationByFollowerId = new HashMap<>();
        for (NewFollowerNotificationGraphQLDto notification : notifications) {
            if (notification.getFollowerId() != null) {
                notificationByFollowerId
                        .computeIfAbsent(notification.getFollowerId(), unused -> new ArrayList<>())
                        .add(notification);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window = playgroundUserService.getUsers(followerIds, scrollable, principal);
            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<NewFollowerNotificationGraphQLDto> sources = notificationByFollowerId.get(user.getId());
                if (sources != null) {
                    sources.forEach(notification -> response.put(notification, userGraphQLDto));
                }
            }
            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "GameStartedNotification", field = "game")
    public Map<GameStartedNotificationGraphQLDto, GameGraphQLDto> game(
            List<GameStartedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, GameStartedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameQuestionNotification", field = "game")
    public Map<GameQuestionNotificationGraphQLDto, GameGraphQLDto> gameQuestionGame(
            List<GameQuestionNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, GameQuestionNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameReminderNotification", field = "game")
    public Map<GameReminderNotificationGraphQLDto, GameGraphQLDto> gameReminderGame(
            List<GameReminderNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, GameReminderNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameRescheduledNotification", field = "game")
    public Map<GameRescheduledNotificationGraphQLDto, GameGraphQLDto> gameRescheduledGame(
            List<GameRescheduledNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, GameRescheduledNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameCancelledNotification", field = "game")
    public Map<GameCancelledNotificationGraphQLDto, GameGraphQLDto> gameCancelledGame(
            List<GameCancelledNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, GameCancelledNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GameResumedNotification", field = "game")
    public Map<GameResumedNotificationGraphQLDto, GameGraphQLDto> gameResumedGame(
            List<GameResumedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, GameResumedNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "GamesChangedNotification", field = "games")
    public Map<GamesChangedNotificationGraphQLDto, List<GameGraphQLDto>> gamesChangedGames(
            List<GamesChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGameListsForNotifications(
                notifications, GamesChangedNotificationGraphQLDto::getGameIds, principal);
    }

    @BatchMapping(typeName = "YourAnswerChangedNotification", field = "games")
    public Map<YourAnswerChangedNotificationGraphQLDto, List<GameGraphQLDto>> yourAnswerChangedGames(
            List<YourAnswerChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGameListsForNotifications(
                notifications, YourAnswerChangedNotificationGraphQLDto::getGameIds, principal);
    }

    @BatchMapping(typeName = "YourAnswerChangedNotification", field = "changedBy")
    public Map<YourAnswerChangedNotificationGraphQLDto, UserGraphQLDto> yourAnswerChangedBy(
            List<YourAnswerChangedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return resolveUsersForNotifications(
                notifications,
                unlessHidden(YourAnswerChangedNotificationGraphQLDto::getChangedById, blockedUserContext),
                principal);
    }

    @BatchMapping(typeName = "PlaceFreeNotification", field = "game")
    public Map<PlaceFreeNotificationGraphQLDto, GameGraphQLDto> placeFreeGame(
            List<PlaceFreeNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, PlaceFreeNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "AthleteCannotComeNotification", field = "game")
    public Map<AthleteCannotComeNotificationGraphQLDto, GameGraphQLDto> athleteCannotComeGame(
            List<AthleteCannotComeNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(
                notifications, AthleteCannotComeNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "AthleteCannotComeNotification", field = "user")
    public Map<AthleteCannotComeNotificationGraphQLDto, UserGraphQLDto> athleteCannotComeUser(
            List<AthleteCannotComeNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return resolveUsersForNotifications(
                notifications,
                unlessHidden(AthleteCannotComeNotificationGraphQLDto::getUserId, blockedUserContext),
                principal);
    }

    private static <T> Function<T, Long> unlessHidden(
            Function<T, Long> userIdExtractor, BlockedUserContext blockedUserContext) {
        return notification -> {
            Long userId = userIdExtractor.apply(notification);
            return userId == null || PersonDisplay.hides(userId, blockedUserContext) ? null : userId;
        };
    }

    private <T extends NotificationGraphQLDto> Map<T, List<GameGraphQLDto>> resolveGameListsForNotifications(
            List<T> notifications, Function<T, List<Long>> gameIdsExtractor, PlaygroundPrincipal principal) {
        Set<Long> gameIds = notifications.stream()
                .flatMap(notification -> gameIdsExtractor.apply(notification).stream())
                .collect(Collectors.toSet());
        Map<Long, GameGraphQLDto> games = gameGraphQLDtoFactory.createMap(gameService
                .getGames(gameIds, Scrollable.ofSize(gameIds.size()), principal)
                .getContent());
        return notifications.stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        notification -> gameIdsExtractor.apply(notification).stream()
                                .map(games::get)
                                .filter(Objects::nonNull)
                                .toList()));
    }

    @BatchMapping(typeName = "AddedToGameNotification", field = "game")
    public Map<AddedToGameNotificationGraphQLDto, GameGraphQLDto> addedToGameGame(
            List<AddedToGameNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveGamesForNotifications(notifications, AddedToGameNotificationGraphQLDto::getGameId, principal);
    }

    @BatchMapping(typeName = "AddedToGameNotification", field = "addedBy")
    public Map<AddedToGameNotificationGraphQLDto, UserGraphQLDto> addedToGameAddedBy(
            List<AddedToGameNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForNotifications(notifications, AddedToGameNotificationGraphQLDto::getActorId, principal);
    }

    private <T extends NotificationGraphQLDto> Map<T, GameGraphQLDto> resolveGamesForNotifications(
            List<T> notifications, Function<T, Long> gameIdExtractor, PlaygroundPrincipal principal) {
        Set<Long> gameIds = notifications.stream()
                .map(gameIdExtractor)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<T, GameGraphQLDto> response = new HashMap<>();
        Map<Long, List<T>> notificationByGameId = new HashMap<>();
        for (T notification : notifications) {
            Long gameId = gameIdExtractor.apply(notification);
            if (gameId != null) {
                notificationByGameId
                        .computeIfAbsent(gameId, unused -> new ArrayList<>())
                        .add(notification);
            }
        }

        boolean hasNext;
        do {
            Window<Game> window = gameService.getGames(gameIds, scrollable, principal);
            Map<Long, GameGraphQLDto> dtoByGameId = gameGraphQLDtoFactory.createMap(window.getContent());
            for (Map.Entry<Long, GameGraphQLDto> entry : dtoByGameId.entrySet()) {
                List<T> sources = notificationByGameId.get(entry.getKey());
                if (sources != null) {
                    sources.forEach(notification -> response.put(notification, entry.getValue()));
                }
            }
            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "GameInvitationReceivedNotification", field = "inviter")
    public Map<GameInvitationReceivedNotificationGraphQLDto, UserGraphQLDto> gameInvitationInviter(
            List<GameInvitationReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForNotifications(
                notifications, GameInvitationReceivedNotificationGraphQLDto::getInviterId, principal);
    }

    @BatchMapping(typeName = "GameInvitationReceivedNotification", field = "game")
    public Map<GameInvitationReceivedNotificationGraphQLDto, GameGraphQLDto> gameInvitationGame(
            List<GameInvitationReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> gameIds = notifications.stream()
                .map(GameInvitationReceivedNotificationGraphQLDto::getGameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, GameGraphQLDto> gameCache = new HashMap<>();
        if (!gameIds.isEmpty()) {
            var scrollable = Scrollable.ofSize(gameIds.size());
            gameCache.putAll(gameGraphQLDtoFactory.createMap(
                    gameService.getGames(gameIds, scrollable, principal).getContent()));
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

    @BatchMapping(typeName = "FollowRequestReceivedNotification", field = "requester")
    public Map<FollowRequestReceivedNotificationGraphQLDto, UserGraphQLDto> followRequestRequester(
            List<FollowRequestReceivedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForNotifications(
                notifications, FollowRequestReceivedNotificationGraphQLDto::getRequesterId, principal);
    }

    @BatchMapping(typeName = "FollowRequestReceivedNotification", field = "followRequest")
    public Map<FollowRequestReceivedNotificationGraphQLDto, FollowRequestGraphQLDto> followRequestOnNotification(
            List<FollowRequestReceivedNotificationGraphQLDto> notifications) {
        Set<Long> requestIds = notifications.stream()
                .map(FollowRequestReceivedNotificationGraphQLDto::getRequestId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, FollowRequestGraphQLDto> requestCache = new HashMap<>();
        if (!requestIds.isEmpty()) {
            List<FollowRequest> requests = followRequestRepository.findAllById(requestIds);
            for (FollowRequest req : requests) {
                requestCache.put(req.getId(), conversionService.convert(req, FollowRequestGraphQLDto.class));
            }
        }

        Map<FollowRequestReceivedNotificationGraphQLDto, FollowRequestGraphQLDto> response = new HashMap<>();
        for (FollowRequestReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, requestCache.get(notification.getRequestId()));
        }
        return response;
    }

    @BatchMapping(typeName = "FollowRequestApprovedNotification", field = "approver")
    public Map<FollowRequestApprovedNotificationGraphQLDto, UserGraphQLDto> followRequestApprover(
            List<FollowRequestApprovedNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return resolveUsersForNotifications(
                notifications, FollowRequestApprovedNotificationGraphQLDto::getApproverId, principal);
    }

    private <T extends NotificationGraphQLDto> Map<T, UserGraphQLDto> resolveUsersForNotifications(
            List<T> notifications, Function<T, Long> userIdExtractor, PlaygroundPrincipal principal) {
        Set<Long> userIds = notifications.stream()
                .map(userIdExtractor)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, UserGraphQLDto> userCache = new HashMap<>();
        if (!userIds.isEmpty()) {
            Scrollable scrollable = Scrollable.ofSize(userIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(userIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<T, UserGraphQLDto> response = new HashMap<>();
        for (T notification : notifications) {
            response.put(notification, userCache.get(userIdExtractor.apply(notification)));
        }
        return response;
    }
}
