package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import com.netflix.graphql.dgs.exceptions.DgsEntityNotFoundException;
import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;
import com.wilton.playground.api.graphql.game.service.PlayerDataFetcher;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.game.service.PlayerService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@DgsComponent
public class PlayerDataFetcherImpl implements PlayerDataFetcher {
    private final PlayerService playerService;
    private final ConversionService conversionService;

    @Autowired
    public PlayerDataFetcherImpl(PlayerService playerService, ConversionService conversionService) {
        this.playerService = playerService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsQuery
    public PlayerGraphQLDto player(@InputArgument Long id) {
        return playerService.getPlayer(id)
                .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                .orElseThrow(() -> new DgsEntityNotFoundException(ResourceNotFoundException.getErrorMessage("player", "id", id)));
    }

    @Override
    @DgsQuery
    @PreAuthorize("isAuthenticated()")
    public PlayerGraphQLDto currentPlayer(@AuthenticationPrincipal Jwt principal) {
        return playerService.getPlayer(principal)
                .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                .orElseThrow(() -> new DgsEntityNotFoundException(ResourceNotFoundException.getErrorMessage("player", "created_by", SecurityUtil.getPrincipalEmail(principal))));
    }
}
