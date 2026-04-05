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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    @Autowired
    public PlayerController(PlayerService playerService, ConversionService conversionService) {
        this.playerService = playerService;
        this.conversionService = conversionService;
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
