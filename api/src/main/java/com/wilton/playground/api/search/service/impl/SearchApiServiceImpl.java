package com.wilton.playground.api.search.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.search.controller.dto.ApiFilter;
import com.wilton.playground.api.search.service.SearchApiService;
import com.wilton.playground.common.domain.search.AbstractFilter;
import com.wilton.playground.game.domain.search.SearchableGameField;
import com.wilton.playground.game.service.GameService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class SearchApiServiceImpl implements SearchApiService {
    private final GameService gameService;
    private final ConversionService conversionService;
    @Autowired
    public SearchApiServiceImpl(GameService gameService, ConversionService conversionService) {
        this.gameService = gameService;
        this.conversionService = conversionService;
    }

    @Override
    public Page<GameDto.Response.Full> searchGames(List<ApiFilter> apiFilters, Pageable pageable) {
        List<AbstractFilter<SearchableGameField>> filters = apiFilters.stream()
                .map(apiFilter -> ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class))
                .toList();
        return gameService.searchGames(filters, pageable)
                .map(game -> conversionService.convert(game, GameDto.Response.Full.class));
    }
}
