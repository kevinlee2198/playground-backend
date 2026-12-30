package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.controller.dto.AcceptInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityPreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CommunityRefInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.DeclineInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteMembersResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.MemberGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RevokeInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.InvitationService.InvitedPeople;
import com.wilton.playground.user.controller.dto.PersonGraphQLDto;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;

@RestController
class InvitationController {

    private static final Sort NEWEST_FIRST = Sort.by("id").descending();

    private final InvitationService invitationService;
    private final Communities communities;
    private final PersonResolver personResolver;
    private final ConversionService conversionService;

    @Autowired
    InvitationController(
            InvitationService invitationService,
            Communities communities,
            PersonResolver personResolver,
            ConversionService conversionService) {
        this.invitationService = invitationService;
        this.communities = communities;
        this.personResolver = personResolver;
        this.conversionService = conversionService;
    }

    @PreAuthorize("isAuthenticated()")
    @QueryMapping
    public Window<InvitationGraphQLDto> myInvitations(
            ScrollSubrange subrange, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return invitationService.findMine(newestFirst(subrange), principal).map(InvitationGraphQLDto::of);
    }

    @SchemaMapping(typeName = "Community", field = "openInvitations")
    public Window<InvitationGraphQLDto> openInvitations(
            CommunityGraphQLDto community,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return invitationService
                .findOpen(community.getId(), newestFirst(subrange), principal)
                .map(InvitationGraphQLDto::of);
    }

    @BatchMapping(typeName = "Invitation", field = "community")
    public Map<InvitationGraphQLDto, CommunityPreviewGraphQLDto> community(List<InvitationGraphQLDto> invitations) {
        Map<Long, Community> byId = communities
                .findAllById(invitations.stream()
                        .map(InvitationGraphQLDto::communityId)
                        .collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(Community::getId, community -> community));
        Map<InvitationGraphQLDto, CommunityPreviewGraphQLDto> result = new HashMap<>();
        for (InvitationGraphQLDto invitation : invitations) {
            result.put(invitation, CommunityPreviewGraphQLDto.of(byId.get(invitation.communityId())));
        }
        return result;
    }

    @BatchMapping(typeName = "Invitation", field = "invitee")
    public Map<InvitationGraphQLDto, PersonGraphQLDto> invitee(
            List<InvitationGraphQLDto> invitations,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(invitations, InvitationGraphQLDto::inviteeUserId, principal, blockedUserContext);
    }

    @BatchMapping(typeName = "Invitation", field = "invitedBy")
    public Map<InvitationGraphQLDto, PersonGraphQLDto> invitedBy(
            List<InvitationGraphQLDto> invitations,
            @ContextValue(required = false) PlaygroundPrincipal principal,
            @ContextValue(required = false) BlockedUserContext blockedUserContext) {
        return personResolver.accounts(invitations, InvitationGraphQLDto::invitedById, principal, blockedUserContext);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object inviteMembers(
            @Argument CommunityRefInputGraphQLDto in,
            @Argument List<Long> userIds,
            @AuthenticationPrincipal PlaygroundPrincipal principal) {
        InvitedPeople invited = invitationService.invite(in.kind(), in.id(), userIds, principal);
        return new InviteMembersResponseGraphQLDto(
                invited.members().stream().map(MemberGraphQLDto::of).toList(),
                invited.invitations().stream().map(InvitationGraphQLDto::of).toList(),
                invited.notInvited());
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object acceptInvitation(
            @Argument Long invitationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        return new AcceptInvitationResponseGraphQLDto(conversionService.convert(
                invitationService.accept(invitationId, principal), CommunityGraphQLDto.class));
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object declineInvitation(
            @Argument Long invitationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        invitationService.decline(invitationId, principal);
        return new DeclineInvitationResponseGraphQLDto(invitationId);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object revokeInvitation(
            @Argument Long invitationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        invitationService.revoke(invitationId, principal);
        return new RevokeInvitationResponseGraphQLDto(invitationId);
    }

    private static Scrollable newestFirst(ScrollSubrange subrange) {
        return new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                NEWEST_FIRST);
    }
}
