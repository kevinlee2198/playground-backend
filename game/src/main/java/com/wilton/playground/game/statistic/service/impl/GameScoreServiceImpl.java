package com.wilton.playground.game.statistic.service.impl;

import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.statistic.basketball.InternalPointBasedGameTeamScore;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameTeamScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.toSet;

@Service
public class GameScoreServiceImpl implements GameScoreService {
    private final GameService gameService;
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final ConversionService conversionService;

    @Autowired
    public GameScoreServiceImpl(GameService gameService, BasketballBoxScoreRepository basketballBoxScoreRepository, ConversionService conversionService) {
        this.gameService = gameService;
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.conversionService = conversionService;
    }

    @Override
    public List<GameTeamScore> getGameScores(Set<Long> gameIds) {
        List<Game> games = gameService.getGames(gameIds);
        Map<SportType, Set<Long>> gameGrouping = games.stream()
                .collect(Collectors.groupingBy(
                        Game::getSportType,
                        Collectors.mapping(
                                Game::getId,
                                toSet()))
                );
        return gameGrouping.entrySet()
                .stream()
                .map(entry -> getGameScoresBySportType(entry.getKey(), entry.getValue()))
                .flatMap(Collection::stream)
                .toList();
    }

    private Set<GameTeamScore> getGameScoresBySportType(SportType sportType, Set<Long> gameIds) {
        Set<GameTeamScore> gameScores;
        switch (sportType) {
            case BASKETBALL -> gameScores = getGameScoresForPointBasedGame(basketballBoxScoreRepository.findAllGameScores(gameIds));
            default -> throw new IllegalArgumentException("Sportype " + sportType + " is not supported");
        }

        return gameScores;
    }

    private Set<GameTeamScore> getGameScoresForPointBasedGame(Set<InternalPointBasedGameTeamScore> gameTeamScores) {
        return gameTeamScores.stream()
                .map(internalScore -> conversionService.convert(internalScore, GameTeamScore.class))
                .collect(toSet());
    }
}
