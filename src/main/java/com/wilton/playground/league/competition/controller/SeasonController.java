package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.repository.UniqueIndexes;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.core.controller.factory.GameGraphQLDtoFactory;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.controller.dto.CreateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateSeasonResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DeleteSeasonResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.GameSort;
import com.wilton.playground.league.competition.controller.dto.GamesOfInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ScheduleDraftGameGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ScheduleDraftInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetSeasonStatusInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetSeasonStatusResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.StandingRowGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateSeasonResponseGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.ScheduleDraftService;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.competition.service.StandingsService;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SeasonController {

    private static final String REQUEST_INDEX = "season_request_uidx";

    private final SeasonService seasonService;
    private final LeagueService leagueService;
    private final StandingsService standingsService;
    private final ScheduleDraftService scheduleDraftService;
    private final LeagueTeamRepository leagueTeamRepository;
    private final ConversionService conversionService;
    private final GameGraphQLDtoFactory gameGraphQLDtoFactory;

    @Autowired
    SeasonController(
            SeasonService seasonService,
            LeagueService leagueService,
            StandingsService standingsService,
            ScheduleDraftService scheduleDraftService,
            LeagueTeamRepository leagueTeamRepository,
            ConversionService conversionService,
            GameGraphQLDtoFactory gameGraphQLDtoFactory) {
        this.seasonService = seasonService;
        this.leagueService = leagueService;
        this.standingsService = standingsService;
        this.scheduleDraftService = scheduleDraftService;
        this.leagueTeamRepository = leagueTeamRepository;
        this.conversionService = conversionService;
        this.gameGraphQLDtoFactory = gameGraphQLDtoFactory;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createSeason(
            @Argument @Valid CreateSeasonInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        CreateSeasonRequest request = conversionService.convert(input, CreateSeasonRequest.class);
        Season season;
        try {
            season = seasonService.createSeason(request, principal);
        } catch (DataIntegrityViolationException e) {
            if (!UniqueIndexes.isViolated(REQUEST_INDEX, e)) {
                throw e;
            }
            season = seasonService.findCreatedSeason(request, principal).orElseThrow(() -> e);
        }
        return new CreateSeasonResponseGraphQLDto(toSeasonDto(season));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateSeason(
            @Argument UpdateSeasonInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Season season =
                seasonService.updateSeason(conversionService.convert(input, UpdateSeasonRequest.class), principal);
        return new UpdateSeasonResponseGraphQLDto(toSeasonDto(season));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object setSeasonStatus(
            @Argument SetSeasonStatusInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        Season season = seasonService.setSeasonStatus(input.seasonId(), input.status(), principal);
        return new SetSeasonStatusResponseGraphQLDto(toSeasonDto(season));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteSeason(@Argument Long seasonId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        seasonService.deleteSeason(seasonId, principal);
        return new DeleteSeasonResponseGraphQLDto(seasonId);
    }

    @SchemaMapping(typeName = "League", field = "seasons")
    public Window<SeasonGraphQLDto> leagueSeasons(
            LeagueGraphQLDto source, @Argument SeasonStatus status, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        return seasonService
                .findByLeaguePaged(
                        source.getId(), status, new Scrollable(position, limit, GraphQLScrollUtil.NEWEST_FIRST))
                .map(this::toSeasonDto);
    }

    @SchemaMapping(typeName = "League", field = "season")
    public SeasonGraphQLDto leagueSeason(LeagueGraphQLDto source, @Argument Long id) {
        return seasonService
                .findInLeague(id, source.getId())
                .map(this::toSeasonDto)
                .orElse(null);
    }

    @BatchMapping(typeName = "League", field = "currentSeason")
    public Map<LeagueGraphQLDto, SeasonGraphQLDto> currentSeason(List<LeagueGraphQLDto> sources) {
        Set<Long> leagueIds = new HashSet<>();
        for (LeagueGraphQLDto league : sources) {
            leagueIds.add(league.getId());
        }
        Map<Long, Season> currentByLeagueId = seasonService.findCurrentByLeagues(leagueIds);
        Map<LeagueGraphQLDto, SeasonGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            Season season = currentByLeagueId.get(league.getId());
            result.put(league, season != null ? toSeasonDto(season) : null);
        }
        return result;
    }

    @BatchMapping(typeName = "Season", field = "league")
    public Map<SeasonGraphQLDto, LeagueGraphQLDto> seasonLeague(List<SeasonGraphQLDto> sources) {
        Set<Long> leagueIds = new HashSet<>();
        Map<Long, List<SeasonGraphQLDto>> sourcesByLeagueId = new HashMap<>();
        for (SeasonGraphQLDto season : sources) {
            leagueIds.add(season.getLeagueId());
            sourcesByLeagueId
                    .computeIfAbsent(season.getLeagueId(), _ -> new ArrayList<>())
                    .add(season);
        }
        Map<SeasonGraphQLDto, LeagueGraphQLDto> result = new HashMap<>();
        leagueService.findAllByIds(leagueIds).forEach(league -> {
            LeagueGraphQLDto dto = conversionService.convert(league, LeagueGraphQLDto.class);
            List<SeasonGraphQLDto> matching = sourcesByLeagueId.get(league.getId());
            if (matching != null) {
                for (SeasonGraphQLDto src : matching) {
                    result.put(src, dto);
                }
            }
        });
        for (SeasonGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @SchemaMapping(typeName = "Season", field = "games")
    public Window<GameGraphQLDto> seasonGames(
            SeasonGraphQLDto source,
            @Argument GamesOfInputGraphQLDto filter,
            @Argument GameSort sort,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Scrollable scrollable = new Scrollable(position, limit, GameSort.toSort(sort));
        Window<Game> games = seasonService.findGamesForSeason(
                source.getId(), source.getLeagueId(), GamesOfInputGraphQLDto.toFilter(filter), scrollable, principal);
        Map<Long, GameGraphQLDto> dtosById = gameGraphQLDtoFactory.createMap(games.getContent());
        return games.map(game -> dtosById.get(game.getId()));
    }

    @SchemaMapping(typeName = "Season", field = "standings")
    public List<StandingRowGraphQLDto> seasonStandings(SeasonGraphQLDto source) {
        return standingsService.standingsForSeason(source.getId()).stream()
                .map(row -> new StandingRowGraphQLDto(
                        row.teamId(),
                        row.rank(),
                        row.wins(),
                        row.losses(),
                        row.ties(),
                        row.gamesPlayed(),
                        row.winPct()))
                .toList();
    }

    @SchemaMapping(typeName = "Season", field = "scheduleDraft")
    public List<ScheduleDraftGameGraphQLDto> seasonScheduleDraft(
            SeasonGraphQLDto source,
            @Argument @Valid ScheduleDraftInputGraphQLDto input,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return scheduleDraftService
                .findDraft(input.toRequest(source), principal)
                .map(games -> games.stream()
                        .map(game -> new ScheduleDraftGameGraphQLDto(
                                conversionService.convert(game.homeTeam(), LeagueTeamGraphQLDto.class),
                                conversionService.convert(game.awayTeam(), LeagueTeamGraphQLDto.class),
                                game.localStart(),
                                game.court()))
                        .toList())
                .orElse(null);
    }

    @BatchMapping(typeName = "StandingRow", field = "team")
    public Map<StandingRowGraphQLDto, LeagueTeamGraphQLDto> standingRowTeam(List<StandingRowGraphQLDto> sources) {
        Map<StandingRowGraphQLDto, LeagueTeamGraphQLDto> result = new HashMap<>();
        Set<Long> teamIds = new HashSet<>();
        for (StandingRowGraphQLDto row : sources) {
            teamIds.add(row.teamId());
        }
        Map<Long, LeagueTeamGraphQLDto> byId = new HashMap<>();
        for (LeagueTeam team : leagueTeamRepository.findAllById(teamIds)) {
            byId.put(team.getId(), conversionService.convert(team, LeagueTeamGraphQLDto.class));
        }
        for (StandingRowGraphQLDto row : sources) {
            result.put(row, byId.get(row.teamId()));
        }
        return result;
    }

    private SeasonGraphQLDto toSeasonDto(Season season) {
        return conversionService.convert(season, SeasonGraphQLDto.class);
    }
}
