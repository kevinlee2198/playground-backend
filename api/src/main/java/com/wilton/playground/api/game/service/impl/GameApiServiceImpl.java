package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.converter.GameToGameDtoResponseFull;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.common.exception.PlaygroundConversionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import java.util.Optional;

import static com.wilton.playground.common.game.GameStateConstants.GameState;

@Service
public class GameApiServiceImpl implements GameApiService {
    private final GameService gameService;
    private final GameScoreService gameScoreService;
    private final ConversionService conversionService;

    @Autowired
    public GameApiServiceImpl(GameService gameService, GameScoreService gameScoreService, ConversionService conversionService) {
        this.gameService = gameService;
        this.gameScoreService = gameScoreService;
        this.conversionService = conversionService;
    }

    @Override
    public GameDto.Response.Full getGame(Long id) {
        return addGameScoreIfNecessary(gameService.getGame(id).orElseThrow(() -> new ResourceNotFoundException("game", "id", id)));
    }

    @Override
    public GameDto.Response.Full createNewGame(Jwt principal, GameDto.Request.Save request) {
        return saveGame(principal, null, request);
    }

    @Override
    public GameDto.Response.Full saveGame(Jwt principal, Long id, GameDto.Request.Save request) {
        GameSaveRequest requestInternal = conversionService.convert(request, GameSaveRequest.class);
        if (requestInternal == null) {
            throw new PlaygroundConversionException("Unable to convert saveGameRequest to GameSaveRequest");
        }
        requestInternal.setId(id);
        return addGameScoreIfNecessary(gameService.saveGame(principal, requestInternal));
    }

    @Override
    public void deleteGame(Jwt principal, Long id) {
        gameService.deleteGame(principal, id);
    }

    private GameDto.Response.Full addGameScoreIfNecessary(Game game) {
        Optional<GameScore> gameScore = Optional.empty();
        if (GameState.PENDING != game.getGameState()) {
            gameScore = gameScoreService.getGameScore(game);
        }

        return new GameToGameDtoResponseFull().convert(game, gameScore.orElse(null));
    }
}
