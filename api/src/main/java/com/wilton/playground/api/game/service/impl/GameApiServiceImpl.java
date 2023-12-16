package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.common.exception.PlaygroundConversionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

@Service
public class GameApiServiceImpl implements GameApiService {
    private final GameService gameService;
    private final ConversionService conversionService;

    @Autowired
    public GameApiServiceImpl(GameService gameService, ConversionService conversionService) {
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @Override
    public GameDto.Response.Full getGame(Long id) {
        return gameService.getGame(id)
                .map(player -> conversionService.convert(player, GameDto.Response.Full.class))
                .orElseThrow(() -> new ResourceNotFoundException("game", "id", id));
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
        return conversionService.convert(gameService.saveGame(principal, requestInternal), GameDto.Response.Full.class);
    }

    @Override
    public void deleteGame(Jwt principal, Long id) {
        gameService.deleteGame(principal, id);
    }
}
