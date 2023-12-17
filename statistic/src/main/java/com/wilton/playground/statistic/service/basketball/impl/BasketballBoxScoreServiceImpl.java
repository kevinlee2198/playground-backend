package com.wilton.playground.statistic.service.basketball.impl;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.domain.statistic.StatisticEntityId;
import com.wilton.playground.domain.statistic.basketball.BasketballBoxScore;
import com.wilton.playground.domain.statistic.basketball.InternalBasketballGameTeamScore;
import com.wilton.playground.statistic.repository.basketball.BasketballBoxScoreRepository;
import com.wilton.playground.statistic.service.basketball.BasketballBoxScoreService;
import com.wilton.playground.statistic.service.basketball.dto.BasketballBoxScoreSaveRequest;
import com.wilton.playground.statistic.service.basketball.dto.BasketballGameScore;
import com.wilton.playground.statistic.service.basketball.dto.BasketballTeamScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static java.util.stream.Collectors.groupingBy;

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
        BasketballBoxScore detachedBoxScoreStatistics = conversionService.convert(saveRequest, BasketballBoxScore.class);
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

    @Override
    public Set<BasketballGameScore> getScores(Set<Long> gameIds) {
        return basketballBoxScoreRepository.findAllGameScores(gameIds)
                .stream()
                .collect(groupingBy(InternalBasketballGameTeamScore::gameId))
                .entrySet()
                .stream()
                .map(entry -> new BasketballGameScore(entry.getKey(), convertInternalBasketGameTeamScore(entry.getValue())))
                .collect(Collectors.toSet());
    }

    private Set<BasketballTeamScore> convertInternalBasketGameTeamScore(Collection<InternalBasketballGameTeamScore> gameTeamScores) {
        return gameTeamScores.stream()
                .map(gameTeamScore -> new BasketballTeamScore(gameTeamScore.teamInstanceId(), Math.toIntExact(gameTeamScore.points())))
                .collect(Collectors.toSet());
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
