package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.controller.dto.GameGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateSeasonResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DeleteSeasonResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.GameSort;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetSeasonStatusInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetSeasonStatusResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.StandingRowGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateSeasonResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.InvalidDateRangeError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.SeasonEndDatePassedError;
import com.wilton.playground.league.competition.controller.dto.error.SeasonNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.competition.service.StandingsService;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidDateRangeException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.SeasonEndDatePassedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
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
public class SeasonController {

    private final SeasonService seasonService;
    private final LeagueService leagueService;
    private final StandingsService standingsService;
    private final LeagueTeamRepository leagueTeamRepository;
    private final ConversionService conversionService;

    @Autowired
    public SeasonController(
            SeasonService seasonService,
            LeagueService leagueService,
            StandingsService standingsService,
            LeagueTeamRepository leagueTeamRepository,
            ConversionService conversionService) {
        this.seasonService = seasonService;
        this.leagueService = leagueService;
        this.standingsService = standingsService;
        this.leagueTeamRepository = leagueTeamRepository;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createSeason(
            @Argument CreateSeasonInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Season season =
                    seasonService.createSeason(conversionService.convert(input, CreateSeasonRequest.class), principal);
            return new CreateSeasonResponseGraphQLDto(toSeasonDto(season));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InvalidDateRangeException e) {
            return new InvalidDateRangeError(e.getMessage());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateSeason(
            @Argument UpdateSeasonInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Season season =
                    seasonService.updateSeason(conversionService.convert(input, UpdateSeasonRequest.class), principal);
            return new UpdateSeasonResponseGraphQLDto(toSeasonDto(season));
        } catch (SeasonNotFoundException e) {
            return new SeasonNotFoundError(e.getMessage(), input.seasonId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InvalidDateRangeException e) {
            return new InvalidDateRangeError(e.getMessage());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (StaleWriteException e) {
            return new StaleWriteError(e.getMessage(), "Season", input.seasonId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object setSeasonStatus(
            @Argument SetSeasonStatusInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Season season = seasonService.setSeasonStatus(input.seasonId(), input.status(), principal);
            return new SetSeasonStatusResponseGraphQLDto(toSeasonDto(season));
        } catch (SeasonNotFoundException e) {
            return new SeasonNotFoundError(e.getMessage(), input.seasonId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (SeasonEndDatePassedException e) {
            return new SeasonEndDatePassedError(e.getMessage(), e.getSeasonId(), e.getEndDate());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteSeason(@Argument Long seasonId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            seasonService.deleteSeason(seasonId, principal);
            return new DeleteSeasonResponseGraphQLDto(seasonId);
        } catch (SeasonNotFoundException e) {
            return new SeasonNotFoundError(e.getMessage(), seasonId);
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    // ============================================================================
    // Field resolvers
    // ============================================================================

    @SchemaMapping(typeName = "League", field = "seasons")
    public Window<SeasonGraphQLDto> leagueSeasons(
            LeagueGraphQLDto source, @Argument SeasonStatus status, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").descending();
        return seasonService
                .findByLeaguePaged(source.getId(), status, new Scrollable(position, limit, sort))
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
        List<Season> activeSeasons = seasonService.findByLeaguesAndStatus(leagueIds, SeasonStatus.ACTIVE);
        Map<Long, Season> newestByLeagueId = new HashMap<>();
        for (Season season : activeSeasons) {
            Season existing = newestByLeagueId.get(season.getLeagueId());
            if (existing == null || (season.getId() != null && season.getId() > existing.getId())) {
                newestByLeagueId.put(season.getLeagueId(), season);
            }
        }
        Map<LeagueGraphQLDto, SeasonGraphQLDto> result = new HashMap<>();
        for (LeagueGraphQLDto league : sources) {
            Season season = newestByLeagueId.get(league.getId());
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

    /**
     * Games scheduled under this Season, keyset-windowed. Visibility is enforced in the service
     * (reuses the {@code season} read policy): a non-member querying an UNLISTED league's season
     * receives an empty Window rather than the schedule. {@code sort} defaults to
     * {@code SCHEDULED_AT_ASC}; {@code id} is the same-direction secondary key.
     */
    @SchemaMapping(typeName = "Season", field = "games")
    public Window<GameGraphQLDto> seasonGames(
            SeasonGraphQLDto source,
            @Argument GameStatus status,
            @Argument GameSort sort,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        PlaygroundPrincipal effective = principal != null ? principal : SecurityUtil.getAnonymousUser();
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Scrollable scrollable = new Scrollable(position, limit, GameSort.toSort(sort));
        return seasonService
                .findGamesForSeason(source.getId(), source.getLeagueId(), status, scrollable, effective)
                .map(game -> conversionService.convert(game, GameGraphQLDto.class));
    }

    @SchemaMapping(typeName = "Season", field = "standings")
    public List<StandingRowGraphQLDto> seasonStandings(SeasonGraphQLDto source) {
        return standingsService.standingsForSeason(source.getId()).stream()
                .map(row -> new StandingRowGraphQLDto(
                        row.teamId(), row.rank(), row.wins(), row.losses(), row.gamesPlayed(), row.winPct()))
                .toList();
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
