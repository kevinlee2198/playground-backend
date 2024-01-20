package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.ScoreGraphQLDto;
import com.wilton.playground.api.graphql.game.service.impl.ScoresDataLoader.GameTeamScoreId;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameTeamScore;
import org.dataloader.MappedBatchLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static java.util.stream.Collectors.toSet;

@DgsDataLoader(name = "scores")
public class ScoresDataLoader implements MappedBatchLoader<GameTeamScoreId, ScoreGraphQLDto> {
    private final GameScoreService gameScoreService;
    private final ConversionService conversionService;

    @Autowired
    public ScoresDataLoader(GameScoreService gameScoreService, ConversionService conversionService) {
        this.gameScoreService = gameScoreService;
        this.conversionService = conversionService;
    }

    @Override
    public CompletionStage<Map<GameTeamScoreId, ScoreGraphQLDto>> load(Set<GameTeamScoreId> set) {
        return CompletableFuture.supplyAsync(() -> getScores(set));
    }

    private Map<GameTeamScoreId, ScoreGraphQLDto> getScores(Set<GameTeamScoreId> identifiers) {
        List<GameTeamScore> gameTeamScores = gameScoreService.getGameScores(identifiers.stream()
                .map(GameTeamScoreId::gameId)
                .collect(toSet()));

        Map<GameTeamScoreId, ScoreGraphQLDto> returnMap = new HashMap<>();
        for (GameTeamScore gameTeamScore : gameTeamScores) {
            returnMap.put(
                    new GameTeamScoreId(gameTeamScore.gameId(), gameTeamScore.teamInstanceId()),
                    conversionService.convert(gameTeamScore.score(), ScoreGraphQLDto.class));
        }
        return returnMap;
    }

    public record GameTeamScoreId(
            Long gameId,
            Long teamId
    ) {
    }
}
