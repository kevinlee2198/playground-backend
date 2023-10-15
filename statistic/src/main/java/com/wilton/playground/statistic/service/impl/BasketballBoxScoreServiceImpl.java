package com.wilton.playground.statistic.service.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.statistic.domain.StatisticEntityId;
import com.wilton.playground.statistic.domain.basketball.BasketballBoxScore;
import com.wilton.playground.statistic.repository.basketball.BasketballBoxScoreRepository;
import com.wilton.playground.statistic.service.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.dto.BasketballBoxScoreSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Set;

@Service
public class BasketballBoxScoreServiceImpl implements BasketballBoxScoreService {
    private final BasketballBoxScoreRepository basketballBoxScoreRepository;
    private final GameService gameService;

    @Autowired
    public BasketballBoxScoreServiceImpl(BasketballBoxScoreRepository basketballBoxScoreRepository, GameService gameService) {
        this.basketballBoxScoreRepository = basketballBoxScoreRepository;
        this.gameService = gameService;
    }

    @Override
    public Page<BasketballBoxScore> getBoxScores(List<Long> gameIds, List<Long> playerIds, Pageable pageable) {
        if (CollectionUtils.isEmpty(gameIds) && CollectionUtils.isEmpty(playerIds)) {
            return Page.empty(pageable);
        }

        if (!CollectionUtils.isEmpty(gameIds) && !CollectionUtils.isEmpty(playerIds)) {
            return basketballBoxScoreRepository.findAllByGame_IdInAndPlayer_IdIn(gameIds, playerIds, pageable);
        } else if (CollectionUtils.isEmpty(gameIds)) {
            return basketballBoxScoreRepository.findAllByPlayer_IdIn(playerIds, pageable);
        } else {
            return basketballBoxScoreRepository.findAllByGame_IdIn(gameIds, pageable);
        }
    }

    @Override
    @Transactional
    public BasketballBoxScore saveBoxScore(BasketballBoxScoreSaveRequest saveRequest) {
        Game game = getGameAndValidateType(saveRequest.getGameId());
        Player player = new Player(saveRequest.getPlayerId());
        BasketballBoxScore detachedBoxScoreStatistics = new BasketballBoxScore(saveRequest);
        detachedBoxScoreStatistics.setPlayer(player);
        detachedBoxScoreStatistics.setGame(game);
        detachedBoxScoreStatistics.setId(new StatisticEntityId(player.getId(), game.getId()));
        return basketballBoxScoreRepository.save(detachedBoxScoreStatistics);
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
}
