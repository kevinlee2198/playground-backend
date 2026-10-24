package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

/**
 * League-module contribution to the core-owned {@code Game} type. Resolves {@code Game.league} and
 * {@code Game.season} via batch mappings to avoid N+1 queries when a games connection is rendered.
 *
 * <p>A game can be readable when its league isn't (a PUBLIC game in an UNLISTED league), so both
 * fields are {@code null} unless the viewer may read the game's league.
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
    public Map<GameGraphQLDto, LeagueGraphQLDto> gameLeague(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, LeagueGraphQLDto> leaguesById = new HashMap<>();
        for (League league : readableLeagues(games, principal)) {
            leaguesById.put(league.getId(), conversionService.convert(league, LeagueGraphQLDto.class));
        }
        Map<GameGraphQLDto, LeagueGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            result.put(game, leaguesById.get(game.getLeagueId()));
        }
        return result;
    }

    @BatchMapping(typeName = "Game", field = "season")
    public Map<GameGraphQLDto, SeasonGraphQLDto> gameSeason(
            List<GameGraphQLDto> games, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> readableLeagueIds = new HashSet<>();
        for (League league : readableLeagues(games, principal)) {
            readableLeagueIds.add(league.getId());
        }
        Set<Long> seasonIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            if (game.getSeasonId() != null && readableLeagueIds.contains(game.getLeagueId())) {
                seasonIds.add(game.getSeasonId());
            }
        }
        Map<Long, SeasonGraphQLDto> seasonsById = new HashMap<>();
        for (Season season : seasonRepository.findAllById(seasonIds)) {
            seasonsById.put(season.getId(), conversionService.convert(season, SeasonGraphQLDto.class));
        }
        Map<GameGraphQLDto, SeasonGraphQLDto> result = new HashMap<>();
        for (GameGraphQLDto game : games) {
            result.put(game, seasonsById.get(game.getSeasonId()));
        }
        return result;
    }

    private List<League> readableLeagues(List<GameGraphQLDto> games, PlaygroundPrincipal principal) {
        Set<Long> leagueIds = new HashSet<>();
        for (GameGraphQLDto game : games) {
            if (game.getLeagueId() != null) {
                leagueIds.add(game.getLeagueId());
            }
        }
        return leagueService.findReadableByIds(leagueIds, effective(principal));
    }

    private static PlaygroundPrincipal effective(PlaygroundPrincipal principal) {
        return principal != null ? principal : SecurityUtil.getAnonymousUser();
    }
}
