package com.wilton.playground.core.controller;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.SavePlayerInputGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.PlayerSaveRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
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
            @Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Player player = playerService.getPlayerStrict(id, playgroundPrincipal);
        return conversionService.convert(player, PlayerGraphQLDto.class);
    }

    @QueryMapping
    public PlayerGraphQLDto currentPlayer(@AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        if (playgroundPrincipal == null) {
            throw new ResourceNotFoundException("player", "id", "current");
        }

        return playerService
                .getPlayer(playgroundPrincipal)
                .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                .orElse(null);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public PlayerGraphQLDto savePlayer(
            @Argument SavePlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        PlayerSaveRequest saveRequest = conversionService.convert(input, PlayerSaveRequest.class);
        Player player = playerService.savePlayer(saveRequest, playgroundPrincipal);
        return conversionService.convert(player, PlayerGraphQLDto.class);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Long deletePlayer(@Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        playerService.deletePlayer(id, playgroundPrincipal);
        return id;
    }
}
