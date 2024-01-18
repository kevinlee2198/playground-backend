package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsMutation;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.game.dto.EndGameInput;
import com.wilton.playground.api.graphql.game.dto.EndGameResponse;
import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.api.graphql.game.dto.StartGameInput;
import com.wilton.playground.api.graphql.game.dto.StartGameResponse;
import com.wilton.playground.api.graphql.game.service.GameMutation;
import com.wilton.playground.common.game.GameStateConstants.GameEvent;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.state.GameEventService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@DgsComponent
public class GameMutationImpl implements GameMutation {
    private final GameService gameService;
    private final GameEventService gameEventService;
    private final ConversionService conversionService;

    @Autowired
    public GameMutationImpl(GameService gameService, GameEventService gameEventService, ConversionService conversionService) {
        this.gameService = gameService;
        this.gameEventService = gameEventService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public SaveGameResponse saveGame(@AuthenticationPrincipal Jwt principal, @InputArgument SaveGameInput input) {
        GameSaveRequest gameSaveRequest = conversionService.convert(input, GameSaveRequest.class);
        return conversionService.convert(gameService.saveGame(principal, gameSaveRequest), SaveGameResponse.class);
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public StartGameResponse startGame(@AuthenticationPrincipal Jwt principal, @InputArgument StartGameInput input) {
        return new StartGameResponse(gameEventService.triggerEvent(principal, input.id(), GameEvent.START));
    }

    @Override
    @DgsMutation
    @PreAuthorize("isAuthenticated()")
    public EndGameResponse endGame(@AuthenticationPrincipal Jwt principal, @InputArgument EndGameInput input) {
        return new EndGameResponse(gameEventService.triggerEvent(principal, input.id(), GameEvent.FINISH));
    }
}
