package com.wilton.playground.api.search.service.impl;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.converter.GameToGameDtoResponseFull;
import com.wilton.playground.api.search.controller.dto.ApiFilter;
import com.wilton.playground.api.search.service.SearchApiService;
import com.wilton.playground.domain.game.Game;
import com.wilton.playground.domain.search.AbstractFilter;
import com.wilton.playground.game.search.SearchableGameField;
import com.wilton.playground.game.service.GameService;
import com.wilton.playground.game.statistic.service.GameScoreService;
import com.wilton.playground.game.statistic.service.dto.GameScore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.wilton.playground.common.game.GameStateConstants.GameState;

@Service
public class SearchApiServiceImpl implements SearchApiService {
    private final GameService gameService;
    private final GameScoreService gameScoreService;

    @Autowired
    public SearchApiServiceImpl(GameService gameService, GameScoreService gameScoreService) {
        this.gameService = gameService;
        this.gameScoreService = gameScoreService;
    }

    @Override
    public Page<GameDto.Response.Full> searchGames(List<ApiFilter> apiFilters, Pageable pageable) {
        List<AbstractFilter<SearchableGameField>> filters = apiFilters.stream()
                .map(apiFilter -> ApiFilterToFilterConverter.convert(apiFilter, SearchableGameField.class))
                .toList();
        Page<Game> games = gameService.searchGames(filters, pageable);
        Set<Game> gamesToGetScoresFor = games.stream()
                .filter(game -> GameState.PENDING != game.getGameState())
                        .collect(Collectors.toSet());
        Map<Long, GameScore> gameIdToScore = gameScoreService.getGameScores(gamesToGetScoresFor).stream()
                .collect(Collectors.toMap(
                        GameScore::gameId,
                        Function.identity()
                ));
        GameToGameDtoResponseFull converter = new GameToGameDtoResponseFull();
        return games.map(game -> converter.convert(game, gameIdToScore.get(game.getId())));
    }
}
