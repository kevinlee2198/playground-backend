package com.wilton.playground.api.search.service;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.search.controller.dto.ApiFilter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface SearchApiService {
    /**
     * Search games given filters
     *
     * @param apiFilters the filters from the api
     * @param pageable the page of data to get
     * @return page of the searched for games
     */
    Page<GameDto.Response.Full> searchGames(List<ApiFilter> apiFilters, Pageable pageable);
}
