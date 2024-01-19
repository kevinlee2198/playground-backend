package com.wilton.playground.game.statistic.service.impl;

import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.statistic.basketball.InternalPointBasedGameTeamScore;
import com.wilton.playground.game.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import com.wilton.playground.game.statistic.service.dto.GameScoreId;
import com.wilton.playground.game.statistic.service.dto.PointBasedScore;
import com.wilton.playground.game.statistic.service.dto.TeamScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;

@Service
public class GameScoreServiceImpl implements GameScoreService {
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;

    @Autowired
    public GameScoreServiceImpl(BasketballBoxScoreRepository basketballBoxScoreRepository) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
    }

    @Override
    public Map<Long, List<TeamScore>> getGameScores(Set<GameScoreId> gameScoreIds) {
        Map<SportType, Set<Long>> gameGrouping = gameScoreIds.stream()
                .collect(Collectors.groupingBy(
                        GameScoreId::sportType,
                        Collectors.mapping(
                                GameScoreId::id,
                                toSet()))
                );

        return gameGrouping.entrySet()
                .stream()
                .map(entry -> getGameScoresBySportType(entry.getKey(), entry.getValue()))
                .flatMap(Collection::stream)
                .collect(Collectors.groupingBy(
                        GameScore::gameId,
                        Collectors.flatMapping(
                                gameScore -> gameScore.teamScores().stream(),
                                Collectors.toList()
                        ))
                );
    }

    private Set<GameScore> getGameScoresBySportType(SportType sportType, Set<Long> gameIds) {
        Set<GameScore> gameScores;
        switch (sportType) {
            case BASKETBALL -> gameScores = getGameScoresForPointBasedGame(basketballBoxScoreRepository.findAllGameScores(gameIds));
            default -> throw new IllegalArgumentException("Sportype " + sportType + " is not supported");
        }

        return gameScores;
    }

    private Set<GameScore> getGameScoresForPointBasedGame(Set<InternalPointBasedGameTeamScore> gameTeamScores) {
        return gameTeamScores.stream()
                .collect(groupingBy(InternalPointBasedGameTeamScore::gameId))
                .entrySet()
                .stream()
                .map(entry -> new GameScore(entry.getKey(), convertInternalPointBasedGameTeamScore(entry.getValue())))
                .collect(Collectors.toSet());
    }

    private Set<TeamScore> convertInternalPointBasedGameTeamScore(Collection<InternalPointBasedGameTeamScore> gameTeamScores) {
        return gameTeamScores.stream()
                .map(gameTeamScore -> new TeamScore(gameTeamScore.teamInstanceId(), new PointBasedScore(Math.toIntExact(gameTeamScore.points()))))
                .collect(Collectors.toSet());
    }
}
