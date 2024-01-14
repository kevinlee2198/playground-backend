package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiConversionService;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.game.Livestream;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.LivestreamService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.wilton.playground.common.game.GameStateConstants.GameState;

@Service
public class GameApiServiceImpl implements GameApiService {
    private final GameService gameService;
    private final GameScoreService gameScoreService;
    private final LivestreamService livestreamService;
    private final GameApiConversionService gameApiConversionService;

    @Autowired
    public GameApiServiceImpl(GameService gameService, GameScoreService gameScoreService, LivestreamService livestreamService, GameApiConversionService gameApiConversionService) {
        this.gameService = gameService;
        this.gameScoreService = gameScoreService;
        this.livestreamService = livestreamService;
        this.gameApiConversionService = gameApiConversionService;
    }

    @Override
    public GameDto.Response.Full getGame(Long id) {
        return addAdditionalGameInformation(gameService.getGame(id).orElseThrow(() -> new ResourceNotFoundException("game", "id", id)));
    }

    @Override
    public GameDto.Response.Full createNewGame(Jwt principal, GameDto.Request.Save request) {
        return saveGame(principal, null, request);
    }

    @Override
    public GameDto.Response.Full saveGame(Jwt principal, Long id, GameDto.Request.Save request) {
        GameSaveRequest requestInternal = gameApiConversionService.convert(request);
        requestInternal.setId(id);
        return addAdditionalGameInformation(gameService.saveGame(principal, requestInternal));
    }

    @Override
    public void deleteGame(Jwt principal, Long id) {
        gameService.deleteGame(principal, id);
    }

    @Override
    public GameDto.Response.Full addAdditionalGameInformation(Game game) {
        Optional<GameScore> gameScore = Optional.empty();
        Set<Livestream> livestreams = Collections.emptySet();
        if (GameState.PENDING != game.getGameState()) {
            gameScore = gameScoreService.getGameScore(game);
            livestreams = livestreamService.getLivestreamsByGameIds(Collections.singleton(game.getId()));
        }

        return gameApiConversionService.convert(game, gameScore.orElse(null), livestreams);
    }

    @Override
    public Page<GameDto.Response.Full> addAdditionalGameInformation(Page<Game> games) {
        Set<Game> gamesToGetScoresFor = games.stream()
                .filter(game -> GameState.PENDING != game.getGameState())
                .collect(Collectors.toSet());
        Map<Long, GameScore> gameIdToScore = gameScoreService.getGameScores(gamesToGetScoresFor).stream()
                .collect(Collectors.toMap(
                        GameScore::gameId,
                        Function.identity()
                ));
        Map<Long, List<Livestream>> gameIdToLivestream = livestreamService.getLivestreamsByGameIds(gameIdToScore.keySet()).stream()
                .collect(Collectors.groupingBy(livestream -> livestream.getGame().getId()));
        return games.map(game -> gameApiConversionService.convert(
                game,
                gameIdToScore.get(game.getId()),
                gameIdToLivestream.get(game.getId())));
    }
}
