package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.ScoreGraphQLDto;
import com.wilton.playground.api.graphql.game.service.impl.ScoresDataLoader.GameTeamScoreId;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScoreId;
import com.wilton.playground.game.statistic.service.dto.TeamScore;
import org.dataloader.BatchLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

@DgsDataLoader(name = "scores")
public class ScoresDataLoader implements BatchLoader<GameTeamScoreId, ScoreGraphQLDto> {
    private final GameScoreService gameScoreService;
    private final ConversionService conversionService;

    @Autowired
    public ScoresDataLoader(GameScoreService gameScoreService, ConversionService conversionService) {
        this.gameScoreService = gameScoreService;
        this.conversionService = conversionService;
    }

    @Override
    public CompletionStage<List<ScoreGraphQLDto>> load(List<GameTeamScoreId> list) {
        return CompletableFuture.supplyAsync(() -> getScores(list));
    }

    private List<ScoreGraphQLDto> getScores(List<GameTeamScoreId> identifiers) {
        Set<GameScoreId> gameScoreIds = identifiers.stream()
                .map(gameTeamScoreId -> new GameScoreId(gameTeamScoreId.gameId(), gameTeamScoreId.sportType()))
                .collect(Collectors.toSet());
        return gameScoreService.getGameScores(gameScoreIds)
                .values()
                .stream()
                .flatMap(Collection::stream)
                .map(TeamScore::score)
                .map(score -> conversionService.convert(score, ScoreGraphQLDto.class))
                .toList();
    }

    public record GameTeamScoreId(
            Long gameId,
            SportType sportType,
            Long teamId
    ) {
    }
}
