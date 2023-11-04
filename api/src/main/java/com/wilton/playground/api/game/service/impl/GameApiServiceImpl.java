package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.api.search.ApiFilter;
import com.wilton.playground.api.search.ApiFilterToFilterConverter;
import com.wilton.playground.common.domain.search.AbstractFilter;
import com.wilton.playground.common.exception.PlaygroundConversionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.game.domain.search.SearchableGameField;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;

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
    public Page<GameDto.Response.Summary> searchGames(List<ApiFilter> apiFilters, Pageable pageable) {
        List<AbstractFilter<SearchableGameField>> filters = apiFilters.stream()
                .map(apiFilter -> ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class))
                .toList();
        return gameService.searchGames(filters, pageable)
                .map(game -> conversionService.convert(game, GameDto.Response.Summary.class));
    }

    @Override
    public GameDto.Response.Full createNewGame(GameDto.Request.Save request) {
        return saveGame(null, request);
    }

    @Override
    public GameDto.Response.Full saveGame(Long id, GameDto.Request.Save request) {
        GameSaveRequest requestInternal = conversionService.convert(request, GameSaveRequest.class);
        if (requestInternal == null) {
            throw new PlaygroundConversionException("Unable to convert saveGameRequest to GameSaveRequest");
        }
        requestInternal.setId(id);
        return conversionService.convert(gameService.saveGame(requestInternal), GameDto.Response.Full.class);
    }

    @Override
    public void deleteGame(Long id) {
        gameService.deleteGame(id);
    }
}
