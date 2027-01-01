package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.competition.controller.dto.LeagueTeamGraphQLDto;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityPreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkPageGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkPlaceInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkTeamGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.JoinByLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RevokeInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ShareInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.service.InviteLinkService;
import com.wilton.playground.league.shared.service.dto.InviteLinkDestination;
import com.wilton.playground.league.shared.service.dto.JoinedByLink;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class InviteLinkController {

    private final InviteLinkService inviteLinkService;
    private final ConversionService conversionService;

    @Autowired
    InviteLinkController(InviteLinkService inviteLinkService, ConversionService conversionService) {
        this.inviteLinkService = inviteLinkService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public InviteLinkPageGraphQLDto inviteLink(
            @Argument String token, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return inviteLinkService
                .findDestination(token, principal)
                .map(InviteLinkController::page)
                .orElse(null);
    }

    @SchemaMapping(typeName = "League", field = "inviteLink")
    public InviteLinkGraphQLDto leagueInviteLink(
            CommunityGraphQLDto league, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return goodLink(league, principal);
    }

    @SchemaMapping(typeName = "Group", field = "inviteLink")
    public InviteLinkGraphQLDto groupInviteLink(
            CommunityGraphQLDto group, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return goodLink(group, principal);
    }

    @BatchMapping(typeName = "LeagueTeam", field = "inviteLink")
    public Map<LeagueTeamGraphQLDto, InviteLinkGraphQLDto> teamInviteLinks(
            List<LeagueTeamGraphQLDto> teams, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Map<Long, InviteLink> links = inviteLinkService.findGoodOfTeams(
                teams.stream().map(LeagueTeamGraphQLDto::getId).toList(), principal);
        Map<LeagueTeamGraphQLDto, InviteLinkGraphQLDto> result = new HashMap<>();
        for (LeagueTeamGraphQLDto team : teams) {
            InviteLink link = links.get(team.getId());
            result.put(team, link == null ? null : InviteLinkGraphQLDto.of(link));
        }
        return result;
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object shareInviteLink(
            @Argument InviteLinkPlaceInputGraphQLDto in, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        InviteLink link = in.teamId() == null
                ? inviteLinkService.share(in.community().kind(), in.community().id(), principal)
                : inviteLinkService.shareOfTeam(in.teamId(), principal);
        return new ShareInviteLinkResponseGraphQLDto(InviteLinkGraphQLDto.of(link), link.getToken());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object revokeInviteLink(@Argument Long linkId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        inviteLinkService.revoke(linkId, principal);
        return new RevokeInviteLinkResponseGraphQLDto(linkId);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object joinByLink(
            @Argument String token,
            @Argument boolean asCaptain,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        JoinedByLink joined = inviteLinkService.join(token, asCaptain, principal);
        return new JoinByLinkResponseGraphQLDto(
                conversionService.convert(joined.community(), CommunityGraphQLDto.class),
                conversionService.convert(joined.team(), LeagueTeamGraphQLDto.class));
    }

    private InviteLinkGraphQLDto goodLink(CommunityGraphQLDto community, PlaygroundPrincipal principal) {
        return inviteLinkService
                .findGood(community.getId(), principal)
                .map(InviteLinkGraphQLDto::of)
                .orElse(null);
    }

    private static InviteLinkPageGraphQLDto page(InviteLinkDestination destination) {
        Community community = destination.community();
        CommunityPreviewGraphQLDto preview = CommunityPreviewGraphQLDto.of(community);
        return switch (community) {
            case League league ->
                new InviteLinkPageGraphQLDto(
                        preview,
                        league.getSportType(),
                        league.getVisibility() == LeagueVisibility.PUBLIC,
                        destination.viewerIsIn(),
                        InviteLinkTeamGraphQLDto.of(destination.team()),
                        InviteLinkTeamGraphQLDto.of(destination.viewerTeam()),
                        destination.canBeCaptain());
            case Group group ->
                new InviteLinkPageGraphQLDto(
                        preview, group.getSportType(), false, destination.viewerIsIn(), null, null, false);
            default -> throw new IllegalStateException("No link leads to a " + community.getKind());
        };
    }
}
