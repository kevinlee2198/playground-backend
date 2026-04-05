package com.wilton.playground.core.controller;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdatePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdatePlayerResponseGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.UserPreferencesService;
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
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PlayerController {
    private final PlayerService playerService;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;
    private final UserPreferencesService userPreferencesService;

    @Autowired
    public PlayerController(
            PlayerService playerService,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService,
            UserPreferencesService userPreferencesService) {
        this.playerService = playerService;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
        this.userPreferencesService = userPreferencesService;
    }

    @QueryMapping
    public PlayerGraphQLDto player(
            @Argument Long id,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Player player = playerService.getPlayerStrict(id, playgroundPrincipal);
        PlayerGraphQLDto dto = conversionService.convert(player, PlayerGraphQLDto.class);
        if (blockedUserContext != null && dto.userId() != null && blockedUserContext.isBlocked(dto.userId())) {
            return null;
        }
        return dto;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public UpdatePlayerResponseGraphQLDto updatePlayer(
            @Argument UpdatePlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        UpdatePlayerRequest saveRequest = conversionService.convert(input, UpdatePlayerRequest.class);
        Player player = playerService.updatePlayer(saveRequest, playgroundPrincipal);
        return new UpdatePlayerResponseGraphQLDto(conversionService.convert(player, PlayerGraphQLDto.class));
    }

    @BatchMapping(typeName = "User", field = "player")
    public Map<UserGraphQLDto, PlayerGraphQLDto> player(
            List<UserGraphQLDto> users, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return getPlayerForUsers(users, principal);
    }

    @BatchMapping(typeName = "CurrentUser", field = "player")
    public Map<UserGraphQLDto, PlayerGraphQLDto> playerForCurrentUser(
            List<UserGraphQLDto> users, @ContextValue PlaygroundPrincipal principal) {
        return getPlayerForUsers(users, principal);
    }

    @BatchMapping(typeName = "Player", field = "user")
    public Map<PlayerGraphQLDto, UserGraphQLDto> playerUser(
            List<PlayerGraphQLDto> players, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<String> userIds = players.stream()
                .map(PlayerGraphQLDto::userId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<PlayerGraphQLDto, UserGraphQLDto> response = new HashMap<>();

        if (userIds.isEmpty()) {
            players.forEach(p -> response.put(p, null));
            return response;
        }

        Scrollable scrollable = Scrollable.unbounded();

        Map<String, List<PlayerGraphQLDto>> playersByUserId = new HashMap<>();
        for (PlayerGraphQLDto player : players) {
            if (player.userId() != null) {
                playersByUserId
                        .computeIfAbsent(player.userId(), _ -> new ArrayList<>())
                        .add(player);
                response.put(player, null);
            } else {
                response.put(player, null);
            }
        }

        boolean hasNext;
        do {
            Window<PlaygroundUser> window = playgroundUserService.getUsers(userIds, scrollable, principal);

            for (PlaygroundUser user : window) {
                UserGraphQLDto userGraphQLDto = conversionService.convert(user, UserGraphQLDto.class);
                List<PlayerGraphQLDto> sources = playersByUserId.get(user.getId());
                if (sources != null) {
                    sources.forEach(p -> response.put(p, userGraphQLDto));
                }
            }

            hasNext = window.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(window.positionAt(window.size() - 1));
            }
        } while (hasNext);

        userPreferencesService.applyBatchMasking(response.values(), principal);

        return response;
    }

    private Map<UserGraphQLDto, PlayerGraphQLDto> getPlayerForUsers(
            List<UserGraphQLDto> users, PlaygroundPrincipal principal) {
        Set<String> userIds = users.stream().map(UserGraphQLDto::getId).collect(Collectors.toSet());

        Scrollable scrollable = Scrollable.unbounded();

        Map<UserGraphQLDto, PlayerGraphQLDto> response = new HashMap<>();
        Map<String, UserGraphQLDto> userByUserId =
                users.stream().collect(Collectors.toMap(UserGraphQLDto::getId, Function.identity()));

        boolean hasNext;
        do {
            Window<Player> players = playerService.getPlayersForUsers(userIds, scrollable, principal);
            for (Player player : players) {
                response.put(
                        userByUserId.get(player.getPlaygroundUser().getId()),
                        conversionService.convert(player, PlayerGraphQLDto.class));
            }

            hasNext = players.hasNext();
            if (hasNext) {
                scrollable = scrollable.withPosition(players.positionAt(players.size() - 1));
            }
        } while (hasNext);

        return response;
    }
}
