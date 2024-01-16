package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.api.graphql.game.service.GameGraphQLConversionService;
import com.wilton.playground.api.graphql.game.service.GameMutation;
import com.wilton.playground.game.service.GameService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@DgsComponent
public class GameMutationImpl implements GameMutation {
    private final GameService gameService;
    private final GameGraphQLConversionService conversionService;

    @Autowired
    public GameMutationImpl(GameService gameService, GameGraphQLConversionService conversionService) {
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public SaveGameResponse saveGame(@AuthenticationPrincipal Jwt principal, @InputArgument SaveGameInput input) {
        return conversionService.convertToSaveGameResponse(gameService.saveGame(principal, conversionService.convert(input)));
    }
}
