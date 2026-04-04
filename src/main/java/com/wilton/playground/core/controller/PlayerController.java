package com.wilton.playground.core.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdatePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdatePlayerResponseGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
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
}
