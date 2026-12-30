package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.OrganizationGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.PlayerInSeason;
import com.wilton.playground.league.shared.controller.dto.ChangeMemberRoleResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityRefInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.LeaveCommunityResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.MemberFilterInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RemoveMemberResponseGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.league.shared.service.MembershipService.MemberFilter;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import com.wilton.playground.user.service.PersonToShow;
import com.wilton.playground.user.service.PlaygroundUserService;
import com.wilton.playground.user.service.ShownPerson;
import graphql.schema.DataFetchingEnvironment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.dataloader.DataLoader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class MemberController {

    private static final String TEAMS_OF_PLAYERS = "teamsOfPlayers";
    private static final Sort ADMINS_FIRST = Sort.by("placeInList", "joinedAt", "id");

    private final MembershipService membershipService;
    private final PlaygroundUserService playgroundUserService;
    private final PersonDisplay personDisplay;
    private final ConversionService conversionService;

    @Autowired
    MemberController(
            MembershipService membershipService,
            LeagueTeamService leagueTeamService,
            PlaygroundUserService playgroundUserService,
            PersonDisplay personDisplay,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.membershipService = membershipService;
        this.playgroundUserService = playgroundUserService;
        this.personDisplay = personDisplay;
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<PlayerInSeason, List<LeagueTeam>>forName(TEAMS_OF_PLAYERS)
                .registerMappedBatchLoader(
                        (players, _) -> Mono.fromCallable(() -> leagueTeamService.findTeamsOf(players)));
    }

    @SchemaMapping(typeName = "League", field = "members")
    public Window<MemberGraphQLDto> leagueMembers(
            LeagueGraphQLDto league,
            @Argument MemberFilterInputGraphQLDto filter,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return members(league.getId(), filter, subrange, principal, blockedUserContext);
    }

    @SchemaMapping(typeName = "Group", field = "members")
    public Window<MemberGraphQLDto> groupMembers(
            GroupGraphQLDto group,
            @Argument MemberFilterInputGraphQLDto filter,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return members(group.getId(), filter, subrange, principal, blockedUserContext);
    }

    @SchemaMapping(typeName = "Organization", field = "members")
    public Window<MemberGraphQLDto> organizationMembers(
            OrganizationGraphQLDto organization,
            @Argument MemberFilterInputGraphQLDto filter,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return members(organization.getId(), filter, subrange, principal, blockedUserContext);
    }

    private Window<MemberGraphQLDto> members(
            Long communityId,
            MemberFilterInputGraphQLDto filter,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal,
            BlockedUserContext blockedUserContext) {
        MemberFilter wanted = filter == null
                ? new MemberFilter(null, null)
                : new MemberFilter(filter.nameContains(), filter.withoutTeamInSeasonId());
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                ADMINS_FIRST);
        return membershipService
                .findMembers(communityId, wanted, scrollable, principal, blockedUserContext)
                .map(MemberGraphQLDto::of);
    }

    @BatchMapping(typeName = "League", field = "viewerMember")
    public Map<LeagueGraphQLDto, MemberGraphQLDto> leagueViewerMember(
            List<LeagueGraphQLDto> leagues, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return viewerMember(leagues, LeagueGraphQLDto::getId, principal);
    }

    @BatchMapping(typeName = "Group", field = "viewerMember")
    public Map<GroupGraphQLDto, MemberGraphQLDto> groupViewerMember(
            List<GroupGraphQLDto> groups, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return viewerMember(groups, GroupGraphQLDto::getId, principal);
    }

    @BatchMapping(typeName = "Organization", field = "viewerMember")
    public Map<OrganizationGraphQLDto, MemberGraphQLDto> organizationViewerMember(
            List<OrganizationGraphQLDto> organizations, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return viewerMember(organizations, OrganizationGraphQLDto::getId, principal);
    }

    private <C> Map<C, MemberGraphQLDto> viewerMember(
            List<C> communities, Function<C, Long> id, PlaygroundPrincipal principal) {
        Map<Long, Membership> own = principal == null
                ? Map.of()
                : membershipService.findActive(
                        communities.stream().map(id).collect(Collectors.toSet()), principal.id());
        Map<C, MemberGraphQLDto> result = new HashMap<>();
        for (C community : communities) {
            Membership membership = own.get(id.apply(community));
            result.put(community, membership == null ? null : MemberGraphQLDto.of(membership));
        }
        return result;
    }

    @BatchMapping(typeName = "Member", field = "person")
    public Map<MemberGraphQLDto, PersonGraphQLDto> person(
            List<MemberGraphQLDto> members,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        Map<MemberGraphQLDto, UserGraphQLDto> accounts = BatchUserResolver.resolveBatch(
                members, MemberGraphQLDto::userId, principal, playgroundUserService, conversionService);
        Map<MemberGraphQLDto, PersonGraphQLDto> result = new HashMap<>();
        for (MemberGraphQLDto member : members) {
            UserGraphQLDto account = accounts.get(member);
            ShownPerson shown = personDisplay.toFellowMember(
                    new PersonToShow(
                            member.typedName(), member.userId(), account == null ? null : account.getDisplayName()),
                    blockedUserContext);
            result.put(member, new PersonGraphQLDto(shown.name(), shown.accountId() == null ? null : account));
        }
        return result;
    }

    @SchemaMapping(typeName = "Member", field = "teams")
    public CompletableFuture<List<LeagueTeamGraphQLDto>> teams(
            MemberGraphQLDto member, @Argument Long seasonId, DataFetchingEnvironment environment) {
        if (member.userId() == null) {
            return CompletableFuture.completedFuture(List.of());
        }
        DataLoader<PlayerInSeason, List<LeagueTeam>> loader = environment.getDataLoader(TEAMS_OF_PLAYERS);
        return loader.load(new PlayerInSeason(member.communityId(), seasonId, member.userId()))
                .thenApply(teams -> teams.stream()
                        .map(team -> conversionService.convert(team, LeagueTeamGraphQLDto.class))
                        .toList());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object changeMemberRole(
            @Argument Long memberId,
            @Argument MembershipRole role,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new ChangeMemberRoleResponseGraphQLDto(
                MemberGraphQLDto.of(membershipService.changeRole(memberId, role, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object removeMember(@Argument Long memberId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new RemoveMemberResponseGraphQLDto(
                membershipService.remove(memberId, principal).getId());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveCommunity(
            @Argument CommunityRefInputGraphQLDto in, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new LeaveCommunityResponseGraphQLDto(
                membershipService.leave(in.kind(), in.id(), principal).getCommunityId());
    }
}
