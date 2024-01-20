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
import com.wilton.playground.domain.EntityUtil;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameEntityGraphAttribute;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    public DataFetcherResult<GameGraphQLDto> game(@InputArgument Long id, DataFetchingEnvironment dfe) {
        EntityArgumentsHolder argumentsHolder = new EntityArgumentsHolder(dfe);
        Set<GameEntityGraphAttribute> gameEntityGraphAttributes = getGameEntityGraphAttributes(argumentsHolder);
        Game game = gameService.getGame(id, gameEntityGraphAttributes)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
        return DataFetcherResult.<GameGraphQLDto>newResult()
                .localContext(createLocalContext(game, argumentsHolder))
                .data(conversionService.convert(game, GameGraphQLDto.class))
                .build();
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

    private Set<GameEntityGraphAttribute> getGameEntityGraphAttributes(EntityArgumentsHolder argumentsHolder) {
        Set<GameEntityGraphAttribute> gameEntityGraphAttributes = new HashSet<>();
        if (argumentsHolder.teamInstancesArg()) {
            gameEntityGraphAttributes.add(GameEntityGraphAttribute.TEAM_INSTANCES);
        }
        if (argumentsHolder.playersArg()) {
            gameEntityGraphAttributes.add(GameEntityGraphAttribute.PLAYERS);
        }
        if (argumentsHolder.livestreamsArg()) {
            gameEntityGraphAttributes.add(GameEntityGraphAttribute.LIVESTREAMS);
        }
        return gameEntityGraphAttributes;
    }

    private GameLocalContextDto createLocalContext(Game game, EntityArgumentsHolder argumentsHolder) {
        Map<Long, TeamInstance> teamInstanceMap = argumentsHolder.teamInstancesArg() || argumentsHolder.playersArg() ?
                EntityUtil.convertEntitiesToMapById(game.getTeamInstances()) :
                Collections.emptyMap();
        Collection<Livestream> livestreams = argumentsHolder.livestreamsArg() ?
                game.getLivestreams() :
                Collections.emptyList();
        return new GameLocalContextDto(game.getId(), game.getSportType(), teamInstanceMap, livestreams);
    }

    private record GameLocalContextDto(
            Long id,
            SportType sportType,
            Map<Long, TeamInstance> teamInstanceMap,
            Collection<Livestream> livestreams
    ) {
    }

    private static class EntityArgumentsHolder {
        private final boolean teamInstancesArg;
        private final boolean playersArg;
        private final boolean livestreamsArg;

        public EntityArgumentsHolder(DataFetchingEnvironment dfe) {
            this.teamInstancesArg = dfe.getSelectionSet().getFieldsGroupedByResultKey().containsKey("teamInstances");
            this.playersArg = dfe.getSelectionSet().getFieldsGroupedByResultKey().containsKey("players");
            this.livestreamsArg = dfe.getSelectionSet().getFieldsGroupedByResultKey().containsKey("livestreams");
        }

        public boolean teamInstancesArg() {
            return teamInstancesArg;
        }

        public boolean playersArg() {
            return playersArg;
        }

        public boolean livestreamsArg() {
            return livestreamsArg;
        }
    }
}
