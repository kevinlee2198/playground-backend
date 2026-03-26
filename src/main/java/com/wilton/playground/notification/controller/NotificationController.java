package com.wilton.playground.notification.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameInvitationGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.notification.controller.dto.FollowRequestApprovedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.FollowRequestReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameInvitationReceivedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.GameStartedNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NewFollowerNotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.NotificationGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsInputGraphQLDto;
import com.wilton.playground.notification.controller.dto.ReadNotificationsResponseGraphQLDto;
import com.wilton.playground.notification.domain.Notification;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.FollowRequestGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.FollowRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FollowRequestRepository;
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
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;
    private final GameInvitationService gameInvitationService;
    private final ConversionService conversionService;
    private final FollowRequestRepository followRequestRepository;

    @Autowired
    public NotificationController(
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
        Sort sort = Sort.by("createdDate").descending().and(Sort.by("id").descending());
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);

        Window<Notification> notifications =
                notificationService.getNotifications(new Scrollable(position, limit, sort), principal);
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

    @BatchMapping(typeName = "NewFollowerNotification", field = "follower")
    public Map<NewFollowerNotificationGraphQLDto, UserGraphQLDto> follower(
            List<NewFollowerNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> followerIds = notifications.stream()
                .map(NewFollowerNotificationGraphQLDto::getFollowerId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<NewFollowerNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<String, List<NewFollowerNotificationGraphQLDto>> notificationByFollowerId = new HashMap<>();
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
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Set<Long> gameIds = notifications.stream()
                .map(GameStartedNotificationGraphQLDto::getGameId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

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
            Window<Game> window = gameService.getGames(gameIds, scrollable, principal, blockedUserContext);
            Map<Long, GameGraphQLDto> dtoByGameId = gameGraphQLDtoFactory.createMap(window.getContent());
            for (Map.Entry<Long, GameGraphQLDto> entry : dtoByGameId.entrySet()) {
                List<GameStartedNotificationGraphQLDto> sources = notificationByGameId.get(entry.getKey());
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
            gameCache.putAll(gameGraphQLDtoFactory.createMap(gameService
                    .getGames(gameIds, scrollable, principal, blockedUserContext)
                    .getContent()));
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
        Set<String> requesterIds = notifications.stream()
                .map(FollowRequestReceivedNotificationGraphQLDto::getRequesterId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!requesterIds.isEmpty()) {
            var scrollable = Scrollable.ofSize(requesterIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(requesterIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<FollowRequestReceivedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (FollowRequestReceivedNotificationGraphQLDto notification : notifications) {
            response.put(notification, userCache.get(notification.getRequesterId()));
        }
        return response;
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
        Set<String> approverIds = notifications.stream()
                .map(FollowRequestApprovedNotificationGraphQLDto::getApproverId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, UserGraphQLDto> userCache = new HashMap<>();
        if (!approverIds.isEmpty()) {
            var scrollable = Scrollable.ofSize(approverIds.size());
            Window<PlaygroundUser> users = playgroundUserService.getUsers(approverIds, scrollable, principal);
            for (PlaygroundUser user : users) {
                userCache.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }

        Map<FollowRequestApprovedNotificationGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        for (FollowRequestApprovedNotificationGraphQLDto notification : notifications) {
            response.put(notification, userCache.get(notification.getApproverId()));
        }
        return response;
    }
}
