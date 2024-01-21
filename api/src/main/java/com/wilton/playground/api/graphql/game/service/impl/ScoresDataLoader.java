package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.ScoreGraphQLDto;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameTeamScore;
import org.dataloader.MappedBatchLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

@DgsDataLoader(name = "scores")
public class ScoresDataLoader implements MappedBatchLoader<Long, ScoreGraphQLDto> {
    private final GameScoreService gameScoreService;
    private final ConversionService conversionService;

    @Autowired
    public ScoresDataLoader(GameScoreService gameScoreService, ConversionService conversionService) {
        this.gameScoreService = gameScoreService;
        this.conversionService = conversionService;
    }

    @Override
    public CompletionStage<Map<Long, ScoreGraphQLDto>> load(Set<Long> set) {
        return CompletableFuture.supplyAsync(() -> getScores(set));
    }

    private Map<Long, ScoreGraphQLDto> getScores(Set<Long> identifiers) {
        return gameScoreService.getGameScores(identifiers).stream()
                .collect(Collectors.toMap(
                        GameTeamScore::teamInstanceId,
                        gameTeamScore -> conversionService.convert(gameTeamScore.score(), ScoreGraphQLDto.class))
                );
    }
}
