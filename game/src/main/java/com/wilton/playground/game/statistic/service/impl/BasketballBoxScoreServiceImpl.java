package com.wilton.playground.game.statistic.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.statistic.StatisticEntityId;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.statistic.repository.BasketballBoxScoreRepository;
import com.wilton.playground.game.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.game.statistic.service.dto.BasketballBoxScoreSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BasketballBoxScoreServiceImpl implements BasketballBoxScoreService {
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final GameService gameService;
    private final ConversionService conversionService;

    @Autowired
    public BasketballBoxScoreServiceImpl(BasketballBoxScoreRepository basketballBoxScoreRepository, GameService gameService, ConversionService conversionService) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @Override
    public List<BasketballBoxScore> getBoxScores(List<Long> gameIds, List<Long> playerIds) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return Collections.emptyList();
        }

        Sort.Order gameOrder = Sort.Order.asc("gameId");
        Sort.Order playerOrder = Sort.Order.asc("playerId");
        Sort sort = Sort.by(gameOrder, playerOrder);
        Pageable pageable = PageRequest.of(0, 50, sort);
        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(gameIds, playerIds, pageable).stream().toList();
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return basketballBoxScoreRepository.findAllByPlayer_IdIn(playerIds, pageable).stream().toList();
        } else {
            return basketballBoxScoreRepository.findAllByGame_IdIn(gameIds, pageable).stream().toList();
        }
    }

    @Override
    @Transactional
    public BasketballBoxScore saveBoxScore(BasketballBoxScoreSaveRequest saveRequest) {
        Game game = getGameAndValidateType(saveRequest.getGameId());
        BasketballBoxScore detachedBoxScoreStatistics = createDetachedBasketballBoxScore(saveRequest, game);
        return basketballBoxScoreRepository.save(detachedBoxScoreStatistics);
    }

    @Override
    public List<BasketballBoxScore> saveBoxScores(Set<BasketballBoxScoreSaveRequest> saveRequest) {
        Map<Long, Game> gameIdToGame = getGamesAndValidateType(saveRequest.stream()
                .map(BasketballBoxScoreSaveRequest::getGameId)
                .collect(Collectors.toSet()));
        Set<BasketballBoxScore> detachedBoxScoreStatistics = saveRequest.stream()
                .map(boxScoreSaveRequest -> createDetachedBasketballBoxScore(boxScoreSaveRequest, gameIdToGame.get(boxScoreSaveRequest.getGameId())))
                .collect(Collectors.toSet());
        return basketballBoxScoreRepository.saveAll(detachedBoxScoreStatistics);
    }

    @Override
    @Transactional
    public void deleteBoxScores(Set<Long> gameIds, Set<Long> playerIds) {
        basketballBoxScoreRepository.deleteAllByGame_IdInAndPlayer_IdIn(gameIds, playerIds);
    }

    // Validates that the gameId is a basketball game
    private Game getGameAndValidateType(Long gameId) {
        Game game = gameService.getGame(gameId)
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", gameId));
        if (SportType.BASKETBALL != game.getSportType()) {
            throw new RuntimeException("Must be a basketball game to save a basketball box score");
        }
        return game;
    }

    private Map<Long, Game> getGamesAndValidateType(Set<Long> gameIds) {
        List<Game> games = gameService.getGames(gameIds);
        games.forEach(game -> {
            if (SportType.BASKETBALL != game.getSportType()) {
                throw new RuntimeException("Must be a basketball game to save a basketball box score");
            }
        });

        return games.stream()
                .collect(Collectors.toMap(
                        Game::getId,
                        Function.identity()));
    }

    private BasketballBoxScore createDetachedBasketballBoxScore(BasketballBoxScoreSaveRequest saveRequest, Game game) {
        Player player = new Player(saveRequest.getPlayerId());
        BasketballBoxScore detachedBoxScoreStatistics = conversionService.convert(saveRequest, BasketballBoxScore.class);
        detachedBoxScoreStatistics.setPlayer(player);
        detachedBoxScoreStatistics.setGame(game);
        detachedBoxScoreStatistics.setId(new StatisticEntityId(player.getId(), game.getId()));
        return detachedBoxScoreStatistics;
    }
}
