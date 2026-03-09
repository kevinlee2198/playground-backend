package com.wilton.playground.user.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.controller.dto.CurrentUserGraphQLDto;
import com.wilton.playground.user.controller.dto.QueryUserInputGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.controller.dto.UserSearchInputGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.BlockedUserContext;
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
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserController {
    private final PlaygroundUserService playgroundUserService;
    private final PlayerService playerService;
    private final ConversionService conversionService;
    private final BlockedUserContext blockedUserContext;

    @Autowired
    public UserController(
            PlaygroundUserService playgroundUserService,
            PlayerService playerService,
            ConversionService conversionService,
            BlockedUserContext blockedUserContext) {
        this.playgroundUserService = playgroundUserService;
        this.playerService = playerService;
        this.conversionService = conversionService;
        this.blockedUserContext = blockedUserContext;
    }

    @QueryMapping
    public UserGraphQLDto user(
            @Argument QueryUserInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        PlaygroundUser user = input.id() != null
                ? playgroundUserService.getUserStrict(input.id(), principal)
                : playgroundUserService.getUserByUsernameStrict(input.username(), principal);
        UserGraphQLDto dto = conversionService.convert(user, UserGraphQLDto.class);
        if (principal != null && dto != null && blockedUserContext.isBlocked(principal.id(), user.getId())) {
            return null;
        }
        return dto;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public CurrentUserGraphQLDto me(@AuthenticationPrincipal PlaygroundPrincipal principal) {
        CurrentUserGraphQLDto response = new CurrentUserGraphQLDto();
        response.setId(principal.id());
        response.setUsername(principal.username());
        response.setFirstName(principal.firstName());
        response.setLastName(principal.lastName());
        response.setDisplayName(principal.displayName());
        response.setEmail(principal.email());
        return response;
    }

    @QueryMapping
    public Window<UserGraphQLDto> searchUsers(
            @Argument UserSearchInputGraphQLDto input,
            ScrollSubrange subrange,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        ScrollPosition position = subrange.position().orElse(ScrollPosition.offset());
        Limit limit = Limit.of(subrange.count().orElse(20));
        Sort sort = Sort.by("id");

        return playgroundUserService
                .searchUsers(input.query(), new Scrollable(position, limit, sort), principal)
                .map(user -> conversionService.convert(user, UserGraphQLDto.class));
    }

    @BatchMapping(typeName = "HasUser", field = "user")
    public Map<HasUserGraphQLDto, UserGraphQLDto> user(
            List<HasUserGraphQLDto> hasUserSources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> userIds =
                hasUserSources.stream().map(HasUserGraphQLDto::getUserId).collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<HasUserGraphQLDto, UserGraphQLDto> response = new HashMap<>();
        Map<String, List<HasUserGraphQLDto>> hasUserByUserId = new HashMap<>();
        for (HasUserGraphQLDto hasUserGraphQLDto : hasUserSources) {
            hasUserByUserId
                    .computeIfAbsent(hasUserGraphQLDto.getUserId(), unused -> new ArrayList<>())
                    .add(hasUserGraphQLDto);
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(userIds, new Scrollable(position, limit, sort), principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<HasUserGraphQLDto> sources = hasUserByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(hasUser -> response.put(hasUser, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "Player", field = "user")
    public Map<PlayerGraphQLDto, UserGraphQLDto> playerUser(
            List<PlayerGraphQLDto> players, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> userIds = players.stream()
                .map(PlayerGraphQLDto::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<PlayerGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        if (userIds.isEmpty()) {
            players.forEach(p -> response.put(p, null));
            return response;
        }

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<String, List<PlayerGraphQLDto>> playersByUserId = new HashMap<>();
        for (PlayerGraphQLDto player : players) {
            if (player.getUserId() != null) {
                playersByUserId
                        .computeIfAbsent(player.getUserId(), unused -> new ArrayList<>())
                        .add(player);
            } else {
                response.put(player, null);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window =
                    playgroundUserService.getUsers(userIds, new Scrollable(position, limit, sort), principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<PlayerGraphQLDto> sources = playersByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(p -> response.put(p, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                position = window.positionAt(window.size() - 1);
            }
        } while (hasNext);

        return response;
    }

    @BatchMapping(typeName = "User", field = "player")
    public Map<UserGraphQLDto, PlayerGraphQLDto> player(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return getPlayer(users, principal);
    }

    @BatchMapping(typeName = "CurrentUser", field = "player")
    public Map<UserGraphQLDto, PlayerGraphQLDto> playerForCurrentUser(
            List<UserGraphQLDto> users, @ContextValue PlaygroundPrincipal principal) {
        return getPlayer(users, principal);
    }

    private Map<UserGraphQLDto, PlayerGraphQLDto> getPlayer(List<UserGraphQLDto> users, PlaygroundPrincipal principal) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());

        ScrollPosition position = ScrollPosition.offset();
        Limit limit = GraphQLScrollUtil.defaultLimit();
        Sort sort = Sort.by("id").ascending();

        Map<UserGraphQLDto, PlayerGraphQLDto> response = new HashMap<>();
        Map<String, UserGraphQLDto> userByUserId =
                users.stream().collect(Collectors.toMap(UserGraphQLDto::getId, Function.identity()));

        boolean hasNext;
        do {
            Window<Player> players =
                    playerService.getPlayersForUsers(userIds, new Scrollable(position, limit, sort), principal);
            for (Player player : players) {
                response.put(
                        userByUserId.get(player.getPlaygroundUser().getId()),
                        conversionService.convert(player, PlayerGraphQLDto.class));
            }

            hasNext = players.hasNext();
            if (hasNext) {
                position = players.positionAt(players.size() - 1);
            }
        } while (hasNext);

        return response;
    }
}
