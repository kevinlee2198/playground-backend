package com.wilton.playground.core.controller;

import com.wilton.playground.common.controller.dto.error.PlayerAlreadyExistsError;
import com.wilton.playground.common.controller.dto.error.PlayerNotFoundError;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.controller.dto.CreatePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.CreatePlayerResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.DeletePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.DeletePlayerResponseGraphQLDto;
import com.wilton.playground.core.controller.dto.PlayerGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdatePlayerInputGraphQLDto;
import com.wilton.playground.core.controller.dto.UpdatePlayerResponseGraphQLDto;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.PlayerService;
import com.wilton.playground.core.service.dto.CreatePlayerRequest;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.service.BlockedUserContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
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
    private final BlockedUserContext blockedUserContext;

    @Autowired
    public PlayerController(
            PlayerService playerService, ConversionService conversionService, BlockedUserContext blockedUserContext) {
        this.playerService = playerService;
        this.conversionService = conversionService;
        this.blockedUserContext = blockedUserContext;
    }

    @QueryMapping
    public PlayerGraphQLDto player(
            @Argument Long id, @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        Player player = playerService.getPlayerStrict(id, playgroundPrincipal);
        PlayerGraphQLDto dto = conversionService.convert(player, PlayerGraphQLDto.class);
        if (playgroundPrincipal != null
                && dto != null
                && dto.getUserId() != null
                && blockedUserContext.isBlocked(playgroundPrincipal.id(), dto.getUserId())) {
            return dto.withFieldsRedacted();
        }
        return dto;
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
    public Object createPlayer(
            @Argument CreatePlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            CreatePlayerRequest request = conversionService.convert(input, CreatePlayerRequest.class);
            Player player = playerService.createPlayer(request, playgroundPrincipal);
            CreatePlayerResponseGraphQLDto response = new CreatePlayerResponseGraphQLDto();
            response.setPlayer(conversionService.convert(player, PlayerGraphQLDto.class));
            return response;
        } catch (DataIntegrityViolationException e) {
            return new PlayerAlreadyExistsError(e.getMessage());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updatePlayer(
            @Argument UpdatePlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            UpdatePlayerRequest saveRequest = conversionService.convert(input, UpdatePlayerRequest.class);
            Player player = playerService.updatePlayer(saveRequest, playgroundPrincipal);
            UpdatePlayerResponseGraphQLDto response = new UpdatePlayerResponseGraphQLDto();
            response.setPlayer(conversionService.convert(player, PlayerGraphQLDto.class));
            return response;
        } catch (ResourceNotFoundException e) {
            return new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deletePlayer(
            @Argument DeletePlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal playgroundPrincipal) {
        try {
            playerService.deletePlayer(input.id(), playgroundPrincipal);
            DeletePlayerResponseGraphQLDto response = new DeletePlayerResponseGraphQLDto();
            response.setId(input.id());
            return response;
        } catch (ResourceNotFoundException e) {
            return new PlayerNotFoundError(e.getMessage(), (Long) e.getFieldValue(), null);
        }
    }
}
