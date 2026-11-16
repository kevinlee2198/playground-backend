package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.AppliedCopyResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.ArchivedLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CopyTeamsFromPreviousSeasonInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.HardDeletedLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.PlannedCopyResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.PlannedTeamCopyGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SeasonGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetLeagueTeamCaptainInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SetLeagueTeamCaptainResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeagueTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.CaptainNotRosteredError;
import com.wilton.playground.league.competition.controller.dto.error.CrossLeaguePlayerError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueTeamNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.SeasonNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.StaleWriteError;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import com.wilton.playground.league.competition.service.dto.CopyTeamsResult;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import com.wilton.playground.league.exception.CaptainNotRosteredException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
public class LeagueTeamController {

    private final LeagueTeamService leagueTeamService;
    private final SeasonRepository seasonRepository;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public LeagueTeamController(
            LeagueTeamService leagueTeamService,
            SeasonRepository seasonRepository,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.leagueTeamService = leagueTeamService;
        this.seasonRepository = seasonRepository;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Mutations
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createLeagueTeam(
            @Argument CreateLeagueTeamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeam team = leagueTeamService.createTeam(
                    conversionService.convert(input, CreateLeagueTeamRequest.class), principal);
            return new CreateLeagueTeamResponseGraphQLDto(toTeamDto(team));
        } catch (SeasonNotFoundException e) {
            return new SeasonNotFoundError(e.getMessage(), input.seasonId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLeagueTeam(
            @Argument UpdateLeagueTeamInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeam team = leagueTeamService.updateTeam(
                    conversionService.convert(input, UpdateLeagueTeamRequest.class), principal);
            return new UpdateLeagueTeamResponseGraphQLDto(toTeamDto(team));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (StaleWriteException e) {
            return new StaleWriteError(e.getMessage(), "LeagueTeam", input.teamId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object setLeagueTeamCaptain(
            @Argument SetLeagueTeamCaptainInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeam team = leagueTeamService.setCaptain(input.teamId(), input.captainUserId(), principal);
            return new SetLeagueTeamCaptainResponseGraphQLDto(toTeamDto(team));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (CaptainNotRosteredException e) {
            return new CaptainNotRosteredError(e.getMessage(), e.getTeamId(), e.getUserId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteLeagueTeam(@Argument Long teamId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            DeleteLeagueTeamResult result = leagueTeamService.deleteTeam(teamId, principal);
            return switch (result) {
                case DeleteLeagueTeamResult.HardDeleted hd -> new HardDeletedLeagueTeamResponseGraphQLDto(hd.teamId());
                case DeleteLeagueTeamResult.Archived archived ->
                    new ArchivedLeagueTeamResponseGraphQLDto(toTeamDto(archived.team()));
            };
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), teamId);
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object copyTeamsFromPreviousSeason(
            @Argument CopyTeamsFromPreviousSeasonInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            CopyTeamsResult result = leagueTeamService.copyTeamsFromPreviousSeason(
                    conversionService.convert(input, CopyTeamsRequest.class), principal);
            return switch (result) {
                case CopyTeamsResult.Planned planned ->
                    new PlannedCopyResponseGraphQLDto(planned.previews().stream()
                            .map(p -> new PlannedTeamCopyGraphQLDto(
                                    p.sourceTeamId(), p.name(), p.color(), p.captainUserId(), p.rosterPlayerIds()))
                            .toList());
                case CopyTeamsResult.Applied applied ->
                    new AppliedCopyResponseGraphQLDto(
                            applied.createdTeams().stream().map(this::toTeamDto).toList());
            };
        } catch (SeasonNotFoundException e) {
            // Either source or target could have thrown — the message carries the id.
            return new SeasonNotFoundError(e.getMessage(), null);
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (CrossLeaguePlayerException e) {
            return new CrossLeaguePlayerError(e.getMessage(), e.getPlayerId(), e.getTeamLeagueId());
        }
    }

    // ============================================================================
    // Field resolvers — LeagueTeam + LeagueTeamRoster
    // ============================================================================

    @SchemaMapping(typeName = "Season", field = "teams")
    public Window<LeagueTeamGraphQLDto> seasonTeams(SeasonGraphQLDto source, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return leagueTeamService
                .findBySeason(source.getId(), new Scrollable(position, limit, sort))
                .map(this::toTeamDto);
    }

    @SchemaMapping(typeName = "League", field = "teams")
    public Window<LeagueTeamGraphQLDto> leagueTeams(
            LeagueGraphQLDto source, @Argument Long seasonId, ScrollSubrange subrange) {
        // Visibility: teams live under a season under a league. A caller who reached this
        // League via the visibility-gated `league(idOrSlug)` must not pivot to another
        // league's seasons just by passing that league's seasonId here. Treat any seasonId
        // that doesn't belong to this League as "0 teams" — indistinguishable from an
        // empty season, so cross-league probes reveal nothing.
        Optional<Season> season = seasonRepository.findById(seasonId);
        if (season.isEmpty() || !season.get().getLeagueId().equals(source.getId())) {
            return Window.from(List.of(), ScrollPosition::offset, false);
        }
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return leagueTeamService
                .findBySeason(seasonId, new Scrollable(position, limit, sort))
                .map(this::toTeamDto);
    }

    @SchemaMapping(typeName = "League", field = "team")
    public LeagueTeamGraphQLDto leagueTeam(LeagueGraphQLDto source, @Argument Long id) {
        return leagueTeamService
                .findInLeague(id, source.getId())
                .map(this::toTeamDto)
                .orElse(null);
    }

    @SchemaMapping(typeName = "LeagueTeam", field = "roster")
    public Window<LeagueTeamRosterGraphQLDto> leagueTeamRoster(
            LeagueTeamGraphQLDto source,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return leagueTeamService
                .findRoster(source.getId(), source.getSeasonId(), new Scrollable(position, limit, sort), principal)
                .map(this::toRosterDto);
    }

    @BatchMapping(typeName = "LeagueTeam", field = "season")
    public Map<LeagueTeamGraphQLDto, SeasonGraphQLDto> leagueTeamSeason(List<LeagueTeamGraphQLDto> sources) {
        Map<Long, List<LeagueTeamGraphQLDto>> sourcesBySeasonId = new HashMap<>();
        for (LeagueTeamGraphQLDto team : sources) {
            sourcesBySeasonId
                    .computeIfAbsent(team.getSeasonId(), _ -> new ArrayList<>())
                    .add(team);
        }
        Map<LeagueTeamGraphQLDto, SeasonGraphQLDto> result = new HashMap<>();
        for (Season season : seasonRepository.findAllById(sourcesBySeasonId.keySet())) {
            SeasonGraphQLDto dto = conversionService.convert(season, SeasonGraphQLDto.class);
            for (LeagueTeamGraphQLDto src : sourcesBySeasonId.get(season.getId())) {
                result.put(src, dto);
            }
        }
        for (LeagueTeamGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueTeam", field = "captain")
    public Map<LeagueTeamGraphQLDto, UserGraphQLDto> leagueTeamCaptain(
            List<LeagueTeamGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, LeagueTeamGraphQLDto::getCaptainUserId, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "LeagueTeamRoster", field = "team")
    public Map<LeagueTeamRosterGraphQLDto, LeagueTeamGraphQLDto> leagueTeamRosterTeam(
            List<LeagueTeamRosterGraphQLDto> sources) {
        Map<Long, List<LeagueTeamRosterGraphQLDto>> sourcesByTeamId = new HashMap<>();
        for (LeagueTeamRosterGraphQLDto entry : sources) {
            sourcesByTeamId
                    .computeIfAbsent(entry.getTeamId(), _ -> new ArrayList<>())
                    .add(entry);
        }
        Map<LeagueTeamRosterGraphQLDto, LeagueTeamGraphQLDto> result = new HashMap<>();
        for (LeagueTeam team : leagueTeamService.findAllByIds(sourcesByTeamId.keySet())) {
            LeagueTeamGraphQLDto dto = toTeamDto(team);
            for (LeagueTeamRosterGraphQLDto src : sourcesByTeamId.get(team.getId())) {
                result.put(src, dto);
            }
        }
        for (LeagueTeamRosterGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    // ============================================================================
    // Helpers
    // ============================================================================

    private LeagueTeamGraphQLDto toTeamDto(LeagueTeam team) {
        return conversionService.convert(team, LeagueTeamGraphQLDto.class);
    }

    private LeagueTeamRosterGraphQLDto toRosterDto(LeagueTeamRoster entry) {
        return conversionService.convert(entry, LeagueTeamRosterGraphQLDto.class);
    }
}
