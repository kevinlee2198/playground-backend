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
import com.wilton.playground.api.graphql.game.service.impl.ScoresDataLoader.GameTeamScoreId;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.game.service.GameService;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;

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
    public DataFetcherResult<GameGraphQLDto> game(@InputArgument Long id, DataFetchingEnvironment dfe) {
        DataFetcherResult.Builder<GameGraphQLDto> resultBuilder = DataFetcherResult.newResult();
        GameGraphQLDto gameDto;
        if (dfe.getSelectionSet().containsAnyOf("teamInstances", "livestreams")) {
            Game game = gameService.getGameEager(id)
                    .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
            resultBuilder.localContext(new GameLocalContextDto(
                    game.getId(),
                    game.getSportType(),
                    game.getTeamInstances()
                            .stream()
                            .collect(Collectors.toMap(
                                    TeamInstance::getId,
                                    Function.identity())),
                    game.getLivestreams()));
            gameDto = conversionService.convert(game, GameGraphQLDto.class);
        } else {
            gameDto = gameService.getGame(id)
                    .map(game -> conversionService.convert(game, GameGraphQLDto.class))
                    .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
        }

        return resultBuilder.data(gameDto).build();
    }

    @DgsData(parentType = "Game")
    public List<TeamInstanceGraphQLDto> teamInstances(DataFetchingEnvironment dfe) {
        GameLocalContextDto localContextDto = dfe.getLocalContext();
        return localContextDto.teamInstanceMap().values()
                .stream()
                .map(teamInstance -> conversionService.convert(teamInstance, TeamInstanceGraphQLDto.class))
                .toList();
    }

    @DgsData(parentType = "TeamInstance")
    public List<PlayerGraphQLDto> players(DataFetchingEnvironment dfe) {
        TeamInstanceGraphQLDto source = dfe.getSource();
        GameLocalContextDto localContextDto = dfe.getLocalContext();
        return localContextDto.teamInstanceMap().get(source.getId())
                .getPlayers()
                .stream()
                .map(player -> conversionService.convert(player, PlayerGraphQLDto.class))
                .toList();
    }

    @DgsData(parentType = "Game")
    public List<LivestreamGraphQLDto> livestreams(DataFetchingEnvironment dfe) {
        GameLocalContextDto localContextDto = dfe.getLocalContext();
        return localContextDto.livestreams()
                .stream()
                .map(livestream -> conversionService.convert(livestream, LivestreamGraphQLDto.class))
                .toList();
    }

    @DgsData(parentType = "TeamInstance")
    public CompletableFuture<ScoreGraphQLDto> score(DgsDataFetchingEnvironment dfe) {
        TeamInstanceGraphQLDto source = dfe.getSource();
        GameLocalContextDto localContextDto = dfe.getLocalContext();
        DataLoader<GameTeamScoreId, ScoreGraphQLDto> dataLoader = dfe.getDataLoader(ScoresDataLoader.class);
        return dataLoader.load(new GameTeamScoreId(localContextDto.id(), localContextDto.sportType(), source.getId()));
    }

    private record GameLocalContextDto(
            Long id,
            SportType sportType,
            Map<Long, TeamInstance> teamInstanceMap,
            Collection<Livestream> livestreams
    ) {
    }
}
