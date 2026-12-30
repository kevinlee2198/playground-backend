package com.wilton.playground.league.competition.controller;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.controller.dto.AddLeaguePlayerToTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.AddLeaguePlayerToTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamRosterGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeaguePlayerFromTeamInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.RemoveLeaguePlayerFromTeamResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SwapLeagueTeamPlayerInputGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.SwapLeagueTeamPlayerResponseGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.ArchivedLeagueTeamError;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.competition.controller.dto.error.LeaguePlayerNotFoundError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueTeamNotFoundError;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.service.LeaguePlayerService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.exception.ArchivedLeagueTeamException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeaguePlayerNotFoundException;
import com.wilton.playground.league.exception.LeagueTeamNotFoundException;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.ShownPerson;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LeaguePlayerController {

    private final LeaguePlayerService leaguePlayerService;
    private final LeagueTeamService leagueTeamService;
    private final LeagueService leagueService;
    private final MembershipService membershipService;
    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final ConversionService conversionService;

    @Autowired
    LeaguePlayerController(
            LeaguePlayerService leaguePlayerService,
            LeagueTeamService leagueTeamService,
            LeagueService leagueService,
            MembershipService membershipService,
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            ConversionService conversionService) {
        this.leaguePlayerService = leaguePlayerService;
        this.leagueTeamService = leagueTeamService;
        this.leagueService = leagueService;
        this.membershipService = membershipService;
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addLeaguePlayerToTeam(
            @Argument AddLeaguePlayerToTeamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeamRoster entry = leaguePlayerService.addPlayerToTeam(input.teamId(), input.memberId(), principal);
            return new AddLeaguePlayerToTeamResponseGraphQLDto(toRosterDto(entry));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), e.getMemberId());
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
    public Object removeLeaguePlayerFromTeam(
            @Argument RemoveLeaguePlayerFromTeamInputGraphQLDto input,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            LeagueTeamRoster entry =
                    leaguePlayerService.removePlayerFromTeam(input.teamId(), input.memberId(), principal);
            return new RemoveLeaguePlayerFromTeamResponseGraphQLDto(toRosterDto(entry));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), e.getMemberId());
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
                    input.teamId(), input.fromMemberId(), input.toMemberId(), principal);
            return new SwapLeagueTeamPlayerResponseGraphQLDto(
                    toRosterDto(result.removedEntry()), toRosterDto(result.addedEntry()));
        } catch (LeagueTeamNotFoundException e) {
            return new LeagueTeamNotFoundError(e.getMessage(), input.teamId());
        } catch (LeaguePlayerNotFoundException e) {
            return new LeaguePlayerNotFoundError(e.getMessage(), e.getMemberId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (ArchivedLeagueTeamException e) {
            return new ArchivedLeagueTeamError(e.getMessage(), e.getTeamId());
        }
    }

    @BatchMapping(typeName = "LeagueTeamRoster", field = "person")
    public Map<LeagueTeamRosterGraphQLDto, PersonGraphQLDto> leagueTeamRosterPerson(
            List<LeagueTeamRosterGraphQLDto> places,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<Long, Long> leagueByTeam = leagueByTeam(places);
        Set<Long> readable = membershipService.findReadableLists(leagueByTeam.values(), principal);
        Set<Long> publicLeagues = publicOnes(leagueByTeam.values().stream()
                .filter(leagueId -> !readable.contains(leagueId))
                .collect(Collectors.toSet()));
        Map<LeagueTeamRosterGraphQLDto, UserGraphQLDto> accounts = BatchUserResolver.resolveBatch(
                places, LeagueTeamRosterGraphQLDto::getUserId, principal, playgroundUserService, conversionService);
        Map<LeagueTeamRosterGraphQLDto, PersonGraphQLDto> result = new HashMap<>();
        for (LeagueTeamRosterGraphQLDto place : places) {
            UserGraphQLDto account = accounts.get(place);
            PersonToShow person = new PersonToShow(
                    place.getTypedName(), place.getUserId(), account == null ? null : account.getDisplayName());
            Long leagueId = leagueByTeam.get(place.getTeamId());
            ShownPerson shown = readable.contains(leagueId)
                    ? personDisplay.toFellowMember(person, blockedUserContext)
                    : personDisplay.toOutsider(person, publicLeagues.contains(leagueId), blockedUserContext);
            result.put(place, new PersonGraphQLDto(shown.name(), shown.accountId() == null ? null : account));
        }
        return result;
    }

    @BatchMapping(typeName = "LeagueTeamRoster", field = "member")
    public Map<LeagueTeamRosterGraphQLDto, MemberGraphQLDto> leagueTeamRosterMember(
            List<LeagueTeamRosterGraphQLDto> places, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, Long> leagueByTeam = leagueByTeam(places);
        List<Membership> members = membershipService.findActive(
                membershipService.findReadableLists(leagueByTeam.values(), principal),
                places.stream().map(LeagueTeamRosterGraphQLDto::getPersonId).collect(Collectors.toSet()));
        Map<PersonInLeague, MemberGraphQLDto> memberByPerson = new HashMap<>();
        for (Membership member : members) {
            memberByPerson.put(
                    new PersonInLeague(member.getPerson().getId(), member.getCommunityId()),
                    MemberGraphQLDto.of(member));
        }
        Map<LeagueTeamRosterGraphQLDto, MemberGraphQLDto> result = new HashMap<>();
        for (LeagueTeamRosterGraphQLDto place : places) {
            result.put(
                    place,
                    memberByPerson.get(new PersonInLeague(place.getPersonId(), leagueByTeam.get(place.getTeamId()))));
        }
        return result;
    }

    private Set<Long> publicOnes(Set<Long> leagueIds) {
        return leagueIds.isEmpty()
                ? Set.of()
                : leagueService.findAllByIds(leagueIds).stream()
                        .filter(league -> league.getVisibility() == LeagueVisibility.PUBLIC)
                        .map(League::getId)
                        .collect(Collectors.toSet());
    }

    private Map<Long, Long> leagueByTeam(List<LeagueTeamRosterGraphQLDto> places) {
        return leagueTeamService.findLeagueIdByTeamId(
                places.stream().map(LeagueTeamRosterGraphQLDto::getTeamId).collect(Collectors.toSet()));
    }

    private LeagueTeamRosterGraphQLDto toRosterDto(LeagueTeamRoster entry) {
        return conversionService.convert(entry, LeagueTeamRosterGraphQLDto.class);
    }

    private record PersonInLeague(Long personId, Long leagueId) {}
}
