package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityPreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityRefInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkPageGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.JoinByLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RevokeInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ShareInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.service.InviteLinkService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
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
                .findCommunity(token, principal)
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

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object shareInviteLink(
            @Argument CommunityRefInputGraphQLDto in, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        InviteLink link = inviteLinkService.share(in.kind(), in.id(), principal);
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
    public Object joinByLink(@Argument String token, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new JoinByLinkResponseGraphQLDto(
                conversionService.convert(inviteLinkService.join(token, principal), CommunityGraphQLDto.class));
    }

    private InviteLinkGraphQLDto goodLink(CommunityGraphQLDto community, PlaygroundPrincipal principal) {
        return inviteLinkService
                .findGood(community.getId(), principal)
                .map(InviteLinkGraphQLDto::of)
                .orElse(null);
    }

    private static InviteLinkPageGraphQLDto page(Community community) {
        CommunityPreviewGraphQLDto preview = CommunityPreviewGraphQLDto.of(community);
        return switch (community) {
            case League league ->
                new InviteLinkPageGraphQLDto(
                        preview, league.getSportType(), league.getVisibility() == LeagueVisibility.PUBLIC);
            case Group group -> new InviteLinkPageGraphQLDto(preview, group.getSportType(), false);
            default -> throw new IllegalStateException("No link leads to a " + community.getKind());
        };
    }
}
