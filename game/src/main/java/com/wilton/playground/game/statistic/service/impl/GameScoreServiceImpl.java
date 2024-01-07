package com.wilton.playground.game.statistic.service.impl;

import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.statistic.basketball.InternalPointBasedGameTeamScore;
import com.wilton.playground.game.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import com.wilton.playground.game.statistic.service.dto.PointBasedScore;
import com.wilton.playground.game.statistic.service.dto.TeamScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.groupingBy;

@Service
public class GameScoreServiceImpl implements GameScoreService {
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;

    @Autowired
    public GameScoreServiceImpl(BasketballBoxScoreRepository basketballBoxScoreRepository) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
    }

    @Override
    public Optional<GameScore> getGameScore(Game game) {
        Set<GameScore> gameScoreSet = getGameScoresBySportType(game.getSportType(), Set.of(game));
        return gameScoreSet.isEmpty() ?
                Optional.empty() :
                Optional.of(gameScoreSet.iterator().next());
    }

    @Override
    public Set<GameScore> getGameScores(Set<Game> games) {
        Map<SportType, List<Game>> gameGrouping = games.stream()
                .collect(groupingBy(Game::getSportType));
        return gameGrouping.entrySet()
                .stream()
                .map(entry -> getGameScoresBySportType(entry.getKey(), entry.getValue()))
                .flatMap(Collection::stream)
                .collect(Collectors.toSet());
    }

    private Set<GameScore> getGameScoresBySportType(SportType sportType, Collection<Game> games) {
        Set<Long> gameIds = games.stream()
                .map(Game::getId)
                .collect(Collectors.toSet());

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
