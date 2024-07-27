package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.game.dto.SavePlayerInput;
import com.wilton.playground.api.graphql.game.dto.SavePlayerResponse;
import com.wilton.playground.api.graphql.game.service.PlayerMutation;
import com.wilton.playground.game.service.PlayerService;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@DgsComponent
public class PlayerMutationImpl implements PlayerMutation {
    private final PlayerService playerService;
    private final ConversionService conversionService;

    @Autowired
    public PlayerMutationImpl(PlayerService playerService, ConversionService conversionService) {
        this.playerService = playerService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public SavePlayerResponse savePlayer(@AuthenticationPrincipal Jwt principal, @InputArgument SavePlayerInput input) {
        PlayerSaveRequest requestInternal = conversionService.convert(input, PlayerSaveRequest.class);
        return conversionService.convert(playerService.savePlayer(principal, requestInternal), SavePlayerResponse.class);
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public Long deletePlayer() {
        return playerService.deletePlayer();
    }
}
