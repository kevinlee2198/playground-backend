package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsComponent;
import com.netflix.graphql.dgs.DgsData;
import com.netflix.graphql.dgs.DgsDataFetchingEnvironment;
import com.netflix.graphql.dgs.DgsQuery;
import com.netflix.graphql.dgs.InputArgument;
import com.wilton.playground.api.graphql.game.dto.GameGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.LivestreamGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.ScoreGraphQLDto;
import com.wilton.playground.api.graphql.game.dto.TeamInstanceGraphQLDto;
import com.wilton.playground.api.graphql.game.service.GameDataFetcher;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.service.GameService;
import graphql.schema.DataFetchingEnvironment;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@DgsComponent
public class GameDataFetcherImpl implements GameDataFetcher {
    private final GameService gameService;
    private final ConversionService conversionService;

    @Autowired
    public GameDataFetcherImpl(GameService gameService, ConversionService conversionService) {
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @Override
    @DgsQuery
    public GameGraphQLDto game(@InputArgument Long id, DataFetchingEnvironment dfe) {
        return gameService.getGame(id)
                .map(game -> conversionService.convert(game, GameGraphQLDto.class))
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
    }

    @DgsData(parentType = "Game")
    public CompletableFuture<List<TeamInstanceGraphQLDto>> teamInstances(DgsDataFetchingEnvironment dfe) {
        GameGraphQLDto source = dfe.getSource();
        DataLoader<Long, List<TeamInstanceGraphQLDto>> dataLoader = dfe.getDataLoader(TeamInstancesDataLoader.class);
        return dataLoader.load(source.getId());
    }

    @DgsData(parentType = "TeamInstance")
    public CompletableFuture<List<PlayerGraphQLDto>> players(DgsDataFetchingEnvironment dfe) {
        TeamInstanceGraphQLDto source = dfe.getSource();
        DataLoader<Long, List<PlayerGraphQLDto>> dataLoader = dfe.getDataLoader(PlayersDataLoader.class);
        return dataLoader.load(source.getId());
    }

    @DgsData(parentType = "Game")
    public CompletableFuture<List<LivestreamGraphQLDto>> livestreams(DgsDataFetchingEnvironment dfe) {
        GameGraphQLDto source = dfe.getSource();
        DataLoader<Long, List<LivestreamGraphQLDto>> dataLoader = dfe.getDataLoader(LivestreamGraphQLDto.class);
        return dataLoader.load(source.getId());
    }

    @DgsData(parentType = "TeamInstance")
    public CompletableFuture<ScoreGraphQLDto> score(DgsDataFetchingEnvironment dfe) {
        TeamInstanceGraphQLDto source = dfe.getSource();
        DataLoader<Long, ScoreGraphQLDto> dataLoader = dfe.getDataLoader(ScoresDataLoader.class);
        return dataLoader.load(source.getId());
    }
}
