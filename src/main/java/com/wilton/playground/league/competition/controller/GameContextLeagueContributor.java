package com.wilton.playground.league.competition.controller;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * League-module contribution to the core-owned {@code Game} type. Resolves {@code Game.league} and
 * {@code Game.season} via batch mappings to avoid N+1 queries when a games connection is rendered.
 *
 * <p>{@code Game.group} is deferred to PR 8 (the {@code Group} type doesn't exist yet).
 * GameResult-backed resolvers ({@code Game.result}, {@code viewerCanReportResult}, etc.) are
 * deferred to PR 6.
 */
@RestController
public class GameContextLeagueContributor {

    private final LeagueService leagueService;
    private final SeasonRepository seasonRepository;
    private final ConversionService conversionService;

    @Autowired
    public GameContextLeagueContributor(
            LeagueService leagueService, SeasonRepository seasonRepository, ConversionService conversionService) {
        this.leagueService = leagueService;
        this.seasonRepository = seasonRepository;
        this.conversionService = conversionService;
    }

    @BatchMapping(typeName = "Game", field = "league")
    public Map<GameGraphQLDto, LeagueGraphQLDto> gameLeague(List<GameGraphQLDto> games) {
        Map<GameGraphQLDto, LeagueGraphQLDto> result = new HashMap<>();
        Set<Long> leagueIds = new HashSet<>();
        Map<Long, List<GameGraphQLDto>> gamesByLeagueId = new HashMap<>();
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() == null) {
                result.put(game, null);
                continue;
            }
            leagueIds.add(game.getLeagueId());
            gamesByLeagueId
                    .computeIfAbsent(game.getLeagueId(), _ -> new ArrayList<>())
                    .add(game);
        }
        if (leagueIds.isEmpty()) {
            return result;
        }
        for (League league : leagueService.findAllByIds(leagueIds)) {
            LeagueGraphQLDto dto = conversionService.convert(league, LeagueGraphQLDto.class);
            List<GameGraphQLDto> matches = gamesByLeagueId.get(league.getId());
            if (matches != null) {
                for (GameGraphQLDto game : matches) {
                    result.put(game, dto);
                }
            }
        }
        for (GameGraphQLDto game : games) {
            result.putIfAbsent(game, null);
        }
        return result;
    }

    @BatchMapping(typeName = "Game", field = "season")
    public Map<GameGraphQLDto, SeasonGraphQLDto> gameSeason(List<GameGraphQLDto> games) {
        Map<GameGraphQLDto, SeasonGraphQLDto> result = new HashMap<>();
        Set<Long> seasonIds = new HashSet<>();
        Map<Long, List<GameGraphQLDto>> gamesBySeasonId = new HashMap<>();
        for (GameGraphQLDto game : games) {
            if (game.getSeasonId() == null) {
                result.put(game, null);
                continue;
            }
            seasonIds.add(game.getSeasonId());
            gamesBySeasonId
                    .computeIfAbsent(game.getSeasonId(), _ -> new ArrayList<>())
                    .add(game);
        }
        if (seasonIds.isEmpty()) {
            return result;
        }
        for (Season season : seasonRepository.findAllById(seasonIds)) {
            SeasonGraphQLDto dto = conversionService.convert(season, SeasonGraphQLDto.class);
            List<GameGraphQLDto> matches = gamesBySeasonId.get(season.getId());
            if (matches != null) {
                for (GameGraphQLDto game : matches) {
                    result.put(game, dto);
                }
            }
        }
        for (GameGraphQLDto game : games) {
            result.putIfAbsent(game, null);
        }
        return result;
    }
}
