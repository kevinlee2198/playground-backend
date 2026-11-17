package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.AddLeaguePlayerToTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddLeaguePlayerToTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeaguePlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.CreateLeaguePlaceholderPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.DeleteLeaguePlaceholderPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeaguePlayerGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeaguePlayerFromTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeaguePlayerFromTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeaguePlayerInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeaguePlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SwapLeagueTeamPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SwapLeagueTeamPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeaguePlaceholderPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.UpdateLeaguePlaceholderPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.ArchivedLeagueTeamError;
import com.wilton.playground.league.competition.controller.dto.error.CrossLeaguePlayerError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.LeaguePlayerNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueTeamNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.PlaceholderHasReferencesError;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.dto.CreateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.CrossLeaguePlayerException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.LeaguePlayerNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.exception.PlaceholderHasReferencesException;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LeaguePlayerController {

    private final LeaguePlayerService leaguePlayerService;
    private final LeagueService leagueService;
    private final PlaygroundUserService playgroundUserService;
    private final ConversionService conversionService;

    @Autowired
    public LeaguePlayerController(
            LeaguePlayerService leaguePlayerService,
            LeagueService leagueService,
            PlaygroundUserService playgroundUserService,
            ConversionService conversionService) {
        this.leaguePlayerService = leaguePlayerService;
        this.leagueService = leagueService;
        this.playgroundUserService = playgroundUserService;
        this.conversionService = conversionService;
    }

    // ============================================================================
    // Mutations — placeholders
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createLeaguePlaceholderPlayer(
            @Argument CreateLeaguePlaceholderPlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeaguePlayer player = leaguePlayerService.createPlaceholder(
                    conversionService.convert(input, CreateLeaguePlaceholderPlayerRequest.class), principal);
            return new CreateLeaguePlaceholderPlayerResponseGraphQLDto(toPlayerDto(player));
        } catch (LeagueNotFoundException e) {
            return new LeagueNotFoundError(e.getMessage(), input.leagueId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object updateLeaguePlaceholderPlayer(
            @Argument UpdateLeaguePlaceholderPlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeaguePlayer player = leaguePlayerService.updatePlaceholder(
                    conversionService.convert(input, UpdateLeaguePlaceholderPlayerRequest.class), principal);
            return new UpdateLeaguePlaceholderPlayerResponseGraphQLDto(toPlayerDto(player));
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), input.playerId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object deleteLeaguePlaceholderPlayer(
            @Argument Long playerId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            leaguePlayerService.deletePlaceholder(playerId, principal);
            return new DeleteLeaguePlaceholderPlayerResponseGraphQLDto(playerId);
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), playerId);
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (PlaceholderHasReferencesException e) {
            return new PlaceholderHasReferencesError(
                    e.getMessage(), e.getPlayerId(), Math.toIntExact(e.getReferenceCount()));
        }
    }

    // ============================================================================
    // Mutations — roster
    // ============================================================================

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addLeaguePlayerToTeam(
            @Argument AddLeaguePlayerToTeamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeamRoster entry = leaguePlayerService.addPlayerToTeam(input.teamId(), input.playerId(), principal);
            return new AddLeaguePlayerToTeamResponseGraphQLDto(toRosterDto(entry));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), input.playerId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (CrossLeaguePlayerException e) {
            return new CrossLeaguePlayerError(e.getMessage(), e.getPlayerId(), e.getTeamLeagueId());
        } catch (ArchivedLeagueTeamException e) {
            return new ArchivedLeagueTeamError(e.getMessage(), e.getTeamId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeLeaguePlayerFromTeam(
            @Argument RemoveLeaguePlayerFromTeamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeamRoster entry =
                    leaguePlayerService.removePlayerFromTeam(input.teamId(), input.playerId(), principal);
            return new RemoveLeaguePlayerFromTeamResponseGraphQLDto(toRosterDto(entry));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (ArchivedLeagueTeamException e) {
            return new ArchivedLeagueTeamError(e.getMessage(), e.getTeamId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object swapLeagueTeamPlayer(
            @Argument SwapLeagueTeamPlayerInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            SwapLeagueTeamPlayerResult result = leaguePlayerService.swapTeamPlayer(
                    input.teamId(), input.fromPlayerId(), input.toPlayerId(), principal);
            return new SwapLeagueTeamPlayerResponseGraphQLDto(
                    toRosterDto(result.removedEntry()), toRosterDto(result.addedEntry()));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), input.toPlayerId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (CrossLeaguePlayerException e) {
            return new CrossLeaguePlayerError(e.getMessage(), e.getPlayerId(), e.getTeamLeagueId());
        } catch (ArchivedLeagueTeamException e) {
            return new ArchivedLeagueTeamError(e.getMessage(), e.getTeamId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeLeaguePlayer(
            @Argument RemoveLeaguePlayerInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeaguePlayer player = leaguePlayerService.removePlayer(input.playerId(), principal);
            return new RemoveLeaguePlayerResponseGraphQLDto(toPlayerDto(player));
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), input.playerId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        }
    }

    // ============================================================================
    // Field resolvers
    // ============================================================================

    @SchemaMapping(typeName = "League", field = "players")
    public Window<LeaguePlayerGraphQLDto> leaguePlayers(LeagueGraphQLDto source, ScrollSubrange subrange) {
        ScrollPosition position = GraphQLScrollUtil.defaultKeysetPosition(subrange);
        Limit limit = GraphQLScrollUtil.defaultLimit(subrange);
        Sort sort = Sort.by("id").ascending();
        return leaguePlayerService
                .findByLeague(source.getId(), new Scrollable(position, limit, sort))
                .map(this::toPlayerDto);
    }

    @BatchMapping(typeName = "LeaguePlayer", field = "league")
    public Map<LeaguePlayerGraphQLDto, LeagueGraphQLDto> leaguePlayerLeague(List<LeaguePlayerGraphQLDto> sources) {
        Map<Long, List<LeaguePlayerGraphQLDto>> sourcesByLeagueId = new HashMap<>();
        for (LeaguePlayerGraphQLDto player : sources) {
            sourcesByLeagueId
                    .computeIfAbsent(player.getLeagueId(), _ -> new ArrayList<>())
                    .add(player);
        }
        Map<LeaguePlayerGraphQLDto, LeagueGraphQLDto> result = new HashMap<>();
        for (League league : leagueService.findAllByIds(sourcesByLeagueId.keySet())) {
            LeagueGraphQLDto dto = conversionService.convert(league, LeagueGraphQLDto.class);
            for (LeaguePlayerGraphQLDto src : sourcesByLeagueId.get(league.getId())) {
                result.put(src, dto);
            }
        }
        for (LeaguePlayerGraphQLDto src : sources) {
            result.putIfAbsent(src, null);
        }
        return result;
    }

    @BatchMapping(typeName = "LeaguePlayer", field = "user")
    public Map<LeaguePlayerGraphQLDto, UserGraphQLDto> leaguePlayerUser(
            List<LeaguePlayerGraphQLDto> sources,
            @org.springframework.graphql.data.method.annotation.ContextValue(required = false)
                    PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, LeaguePlayerGraphQLDto::getUserId, principal, playgroundUserService, conversionService);
    }

    @BatchMapping(typeName = "LeagueTeamRoster", field = "player")
    public Map<LeagueTeamRosterGraphQLDto, LeaguePlayerGraphQLDto> leagueTeamRosterPlayer(
            List<LeagueTeamRosterGraphQLDto> sources) {
        Map<Long, List<LeagueTeamRosterGraphQLDto>> sourcesByPlayerId = new HashMap<>();
        for (LeagueTeamRosterGraphQLDto entry : sources) {
            sourcesByPlayerId
                    .computeIfAbsent(entry.getPlayerId(), _ -> new ArrayList<>())
                    .add(entry);
        }
        Map<LeagueTeamRosterGraphQLDto, LeaguePlayerGraphQLDto> result = new HashMap<>();
        for (LeaguePlayer player : leaguePlayerService.findAllByIds(sourcesByPlayerId.keySet())) {
            LeaguePlayerGraphQLDto dto = toPlayerDto(player);
            for (LeagueTeamRosterGraphQLDto src : sourcesByPlayerId.get(player.getId())) {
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

    private LeaguePlayerGraphQLDto toPlayerDto(LeaguePlayer player) {
        return conversionService.convert(player, LeaguePlayerGraphQLDto.class);
    }

    private LeagueTeamRosterGraphQLDto toRosterDto(LeagueTeamRoster entry) {
        return conversionService.convert(entry, LeagueTeamRosterGraphQLDto.class);
    }
}
