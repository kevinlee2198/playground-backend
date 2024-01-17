package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.api.graphql.game.service.GameDataFetcher;
import com.wilton.playground.api.graphql.game.service.GameGraphQLConversionService;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.service.GameService;
import org.springframework.beans.factory.annotation.Autowired;

@DgsComponent
public class GameDataFetcherImpl implements GameDataFetcher {
    private final GameService gameService;
    private final GameGraphQLConversionService conversionService;

    @Autowired
    public GameDataFetcherImpl(GameService gameService, GameGraphQLConversionService conversionService) {
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsQuery
    public GameGraphQLDto game(@InputArgument Long id) {
        return gameService.getGameEager(id)
                .map(conversionService::convert)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
    }
}
