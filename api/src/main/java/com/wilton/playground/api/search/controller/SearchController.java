package com.wilton.playground.api.search.controller;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.search.controller.dto.ApiFilter;
import com.wilton.playground.api.search.controller.dto.SearchableFieldInformation;
import com.wilton.playground.api.search.service.SearchApiService;
import com.wilton.playground.game.domain.search.SearchableGameField;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/search")
public class SearchController {
    private final SearchApiService searchApiService;

    @Autowired
    public SearchController(SearchApiService searchApiService) {
        this.searchApiService = searchApiService;
    }

    @GetMapping
    public List<String> getSearchableEntities() {
        return List.of("game");
    }

    @GetMapping("/game")
    public List<SearchableFieldInformation> getSupportedFields() {
        return Arrays.stream(SearchableGameField.values())
                .map(searchableField -> new SearchableFieldInformation(
                        searchableField,
                        searchableField.getOperators()
                )).collect(Collectors.toList());
    }

    @PostMapping("/game")
    public Page<GameDto.Response.Full> searchGames(@Validated @RequestBody List<ApiFilter> filters, Pageable pageable) {
        return searchApiService.searchGames(filters, pageable);
    }
}
