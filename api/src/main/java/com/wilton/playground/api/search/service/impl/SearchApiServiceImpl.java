package com.wilton.playground.api.search.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.service.GameApiService;
import com.wilton.playground.api.search.controller.dto.ApiFilter;
import com.wilton.playground.api.search.service.SearchApiService;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.game.search.SearchableGameField;
import com.wilton.playground.game.service.GameService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class SearchApiServiceImpl implements SearchApiService {
    private final GameService gameService;
    private final GameApiService gameApiService;

    @Autowired
    public SearchApiServiceImpl(GameService gameService, GameApiService gameApiService) {
        this.gameService = gameService;
        this.gameApiService = gameApiService;
    }

    @Override
    public Page<GameDto.Response.Full> searchGames(List<ApiFilter> apiFilters, Pageable pageable) {
        List<AbstractFilter<SearchableGameField>> filters = apiFilters.stream()
                .map(apiFilter -> ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class))
                .toList();
        Page<Game> games = gameService.searchGames(filters, pageable);
        return gameApiService.addAdditionalGameInformation(games);
    }
}
