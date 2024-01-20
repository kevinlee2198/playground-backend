package com.wilton.playground.api.graphql.game.service.impl;

import com.netflix.graphql.dgs.DgsDataLoader;
import com.wilton.playground.api.graphql.game.dto.ScoreGraphQLDto;
import com.wilton.playground.api.graphql.game.service.impl.ScoresDataLoader.GameTeamScoreId;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScoreId;
import com.wilton.playground.game.statistic.service.dto.TeamScore;
import org.dataloader.MappedBatchLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.stream.Collectors;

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
        Set<GameScoreId> gameScoreIds = identifiers.stream()
                .map(gameTeamScoreId -> new GameScoreId(gameTeamScoreId.gameId(), gameTeamScoreId.sportType()))
                .collect(Collectors.toSet());
        Map<GameScoreId, List<TeamScore>> scoresForGames = gameScoreService.getGameScores(gameScoreIds);
        Map<GameTeamScoreId, ScoreGraphQLDto> returnMap = new HashMap<>();
        for (Map.Entry<GameScoreId, List<TeamScore>> entry : scoresForGames.entrySet()) {
            Long gameId = entry.getKey().id();
            SportType sportType = entry.getKey().sportType();
            for (TeamScore teamScore : entry.getValue()) {
                GameTeamScoreId returnId = new GameTeamScoreId(gameId, sportType, teamScore.teamInstanceId());
                returnMap.put(returnId, conversionService.convert(teamScore.score(), ScoreGraphQLDto.class));
            }
        }

        return returnMap;
    }

    public record GameTeamScoreId(
            Long gameId,
            SportType sportType,
            Long teamId
    ) {
    }
}
