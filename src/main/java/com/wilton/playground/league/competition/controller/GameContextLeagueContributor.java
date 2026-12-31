package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSideGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.web.bind.annotation.RestController;

@RestController
class GameContextLeagueContributor {

    private final LeagueService leagueService;
    private final LeagueTeamService leagueTeamService;
    private final SeasonRepository seasonRepository;
    private final ConversionService conversionService;

    @Autowired
    GameContextLeagueContributor(
            LeagueService leagueService,
            LeagueTeamService leagueTeamService,
            SeasonRepository seasonRepository,
            ConversionService conversionService) {
        this.leagueService = leagueService;
        this.leagueTeamService = leagueTeamService;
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

    @BatchMapping(typeName = "GameSide", field = "leagueTeam")
    public Map<GameSideGraphQLDto, LeagueTeamGraphQLDto> sideLeagueTeam(
            List<GameSideGraphQLDto> sides, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> teamIds = sides.stream()
                .map(GameSideGraphQLDto::leagueTeamId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Long> leagueIdByTeamId = leagueTeamService.findLeagueIdByTeamId(teamIds);
        Set<Long> readableLeagueIds =
                leagueService.readableLeagueIds(new HashSet<>(leagueIdByTeamId.values()), principal);
        Set<Long> readableTeamIds = leagueIdByTeamId.entrySet().stream()
                .filter(entry -> readableLeagueIds.contains(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        Map<Long, LeagueTeamGraphQLDto> teamsById = new HashMap<>();
        for (LeagueTeam team : leagueTeamService.findAllByIds(readableTeamIds)) {
            teamsById.put(team.getId(), conversionService.convert(team, LeagueTeamGraphQLDto.class));
        }
        Map<GameSideGraphQLDto, LeagueTeamGraphQLDto> result = new HashMap<>();
        for (GameSideGraphQLDto side : sides) {
            result.put(side, teamsById.get(side.leagueTeamId()));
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
        return leagueService.findReadableByIds(leagueIds, principal);
    }
}
