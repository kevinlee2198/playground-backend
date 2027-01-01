package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.CommunityGameCounts;
import com.wilton.playground.core.service.CommunityGameCounts.PersonInCommunity;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.service.LeagueTeamService;
import com.wilton.playground.league.competition.service.dto.PlayerInSeason;
import com.wilton.playground.league.shared.controller.dto.AddMemberResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ChangeMemberRoleResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ClaimMemberResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityRefInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.LeaveCommunityResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.MemberFilterInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ReleaseMemberResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RemoveMemberResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RenameMemberResponseGraphQLDto;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.league.shared.service.MembershipService.MemberFilter;
import com.wilton.playground.notification.controller.dto.NameTakenNotificationGraphQLDto;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import com.wilton.playground.user.service.PersonDisplay;
import graphql.schema.DataFetchingEnvironment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
    private final PersonResolver personResolver;
    private final CommunityGameCounts communityGameCounts;
    private final ConversionService conversionService;

    @Autowired
    MemberController(
            MembershipService membershipService,
            LeagueTeamService leagueTeamService,
            PersonResolver personResolver,
            CommunityGameCounts communityGameCounts,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.membershipService = membershipService;
        this.personResolver = personResolver;
        this.communityGameCounts = communityGameCounts;
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<PlayerInSeason, List<LeagueTeam>>forName(TEAMS_OF_PLAYERS)
                .registerMappedBatchLoader(
                        (players, _) -> Mono.fromCallable(() -> leagueTeamService.findTeamsOf(players)));
    }

    @SchemaMapping(typeName = "Community", field = "members")
    public Window<MemberGraphQLDto> members(
            CommunityGraphQLDto community,
            @Argument MemberFilterInputGraphQLDto filter,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        MemberFilter wanted = filter == null
                ? new MemberFilter(null, null)
                : new MemberFilter(filter.nameContains(), filter.withoutTeamInSeasonId());
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                ADMINS_FIRST);
        return membershipService
                .findMembers(community.getId(), wanted, scrollable, principal, blockedUserContext)
                .map(MemberGraphQLDto::of);
    }

    @BatchMapping(typeName = "Community", field = "viewerMember")
    public Map<CommunityGraphQLDto, MemberGraphQLDto> viewerMember(
            List<CommunityGraphQLDto> communities, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, Membership> own = principal == null
                ? Map.of()
                : membershipService.findActive(
                        communities.stream().map(CommunityGraphQLDto::getId).collect(Collectors.toSet()),
                        principal.id());
        Map<CommunityGraphQLDto, MemberGraphQLDto> result = new HashMap<>();
        for (CommunityGraphQLDto community : communities) {
            Membership membership = own.get(community.getId());
            result.put(community, membership == null ? null : MemberGraphQLDto.of(membership));
        }
        return result;
    }

    @BatchMapping(typeName = "Member", field = "person")
    public Map<MemberGraphQLDto, PersonGraphQLDto> person(
            List<MemberGraphQLDto> members,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.fellowMembers(
                members, MemberGraphQLDto::userId, MemberGraphQLDto::typedName, principal, blockedUserContext);
    }

    @SchemaMapping(typeName = "Member", field = "typedName")
    public String typedName(
            MemberGraphQLDto member, @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        boolean hidden = member.userId() != null && PersonDisplay.hides(member.userId(), blockedUserContext);
        return hidden ? null : member.typedName();
    }

    @BatchMapping(typeName = "Member", field = "takenNames")
    public Map<MemberGraphQLDto, List<MemberGraphQLDto>> takenNames(
            List<MemberGraphQLDto> members, @ContextValue(required = false) PlaygroundPrincipal principal) {
        List<Membership> names = membershipService.findNamesToGiveBack(
                members.stream().map(MemberGraphQLDto::communityId).collect(Collectors.toSet()),
                members.stream()
                        .map(MemberGraphQLDto::userId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet()),
                principal);
        Map<MemberGraphQLDto, List<MemberGraphQLDto>> result = new HashMap<>();
        for (MemberGraphQLDto member : members) {
            result.put(
                    member,
                    names.stream()
                            .filter(name -> name.getCommunityId().equals(member.communityId())
                                    && name.getUserId().equals(member.userId()))
                            .map(MemberGraphQLDto::of)
                            .toList());
        }
        return result;
    }

    @BatchMapping(typeName = "NameTakenNotification", field = "member")
    public Map<NameTakenNotificationGraphQLDto, MemberGraphQLDto> nameThatWasTaken(
            List<NameTakenNotificationGraphQLDto> notifications,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, Membership> names = membershipService.findReadableNames(
                notifications.stream()
                        .map(NameTakenNotificationGraphQLDto::getMemberId)
                        .collect(Collectors.toSet()),
                principal);
        Map<NameTakenNotificationGraphQLDto, MemberGraphQLDto> result = new HashMap<>();
        for (NameTakenNotificationGraphQLDto notification : notifications) {
            Membership name = names.get(notification.getMemberId());
            result.put(notification, name == null ? null : MemberGraphQLDto.of(name));
        }
        return result;
    }

    @SchemaMapping(typeName = "Member", field = "teams")
    public CompletableFuture<List<LeagueTeamGraphQLDto>> teams(
            MemberGraphQLDto member, @Argument Long seasonId, DataFetchingEnvironment environment) {
        DataLoader<PlayerInSeason, List<LeagueTeam>> loader = environment.getDataLoader(TEAMS_OF_PLAYERS);
        return loader.load(new PlayerInSeason(member.communityId(), seasonId, member.personId()))
                .thenApply(teams -> teams.stream()
                        .map(team -> conversionService.convert(team, LeagueTeamGraphQLDto.class))
                        .toList());
    }

    @BatchMapping(typeName = "Member", field = "gameCount")
    public Map<MemberGraphQLDto, Integer> gameCount(List<MemberGraphQLDto> members) {
        Map<PersonInCommunity, Integer> counts = communityGameCounts.count(members.stream()
                .filter(member -> member.userId() == null)
                .map(MemberController::personInCommunity)
                .toList());
        Map<MemberGraphQLDto, Integer> result = new HashMap<>();
        for (MemberGraphQLDto member : members) {
            result.put(member, member.userId() == null ? counts.getOrDefault(personInCommunity(member), 0) : null);
        }
        return result;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object addMember(
            @Argument CommunityRefInputGraphQLDto in,
            @Argument String name,
            @Argument UUID requestId,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new AddMemberResponseGraphQLDto(
                MemberGraphQLDto.of(membershipService.addTypedName(in.kind(), in.id(), name, requestId, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object renameMember(
            @Argument Long memberId, @Argument String name, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new RenameMemberResponseGraphQLDto(
                MemberGraphQLDto.of(membershipService.rename(memberId, name, principal)));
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
    public Object claimMember(@Argument Long memberId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new ClaimMemberResponseGraphQLDto(MemberGraphQLDto.of(membershipService.claim(memberId, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object releaseMember(@Argument Long memberId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new ReleaseMemberResponseGraphQLDto(MemberGraphQLDto.of(membershipService.release(memberId, principal)));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object leaveCommunity(
            @Argument CommunityRefInputGraphQLDto in, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new LeaveCommunityResponseGraphQLDto(
                membershipService.leave(in.kind(), in.id(), principal).getCommunityId());
    }

    private static PersonInCommunity personInCommunity(MemberGraphQLDto member) {
        return new PersonInCommunity(member.personId(), member.communityId());
    }
}
