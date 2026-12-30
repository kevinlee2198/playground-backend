package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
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
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.graphql.execution.BatchLoaderRegistry;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class InvitationController {

    private static final String INVITEES_AND_INVITERS = "inviteesAndInviters";
    private static final Sort NEWEST_FIRST = Sort.by("id").descending();

    private final InvitationService invitationService;
    private final Communities communities;
    private final ConversionService conversionService;

    @Autowired
    InvitationController(
            InvitationService invitationService,
            Communities communities,
            PersonResolver personResolver,
            ConversionService conversionService,
            BatchLoaderRegistry batchLoaderRegistry) {
        this.invitationService = invitationService;
        this.communities = communities;
        this.conversionService = conversionService;
        batchLoaderRegistry
                .<Long, PersonGraphQLDto>forName(INVITEES_AND_INVITERS)
                .registerMappedBatchLoader((userIds, environment) -> Mono.fromCallable(() -> personResolver.accounts(
                        List.copyOf(userIds),
                        Function.identity(),
                        SecurityUtil.principalIn(environment.getContext()),
                        SecurityUtil.blockedUserContextIn(environment.getContext()))));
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

    @SchemaMapping(typeName = "Invitation", field = "invitee")
    public CompletableFuture<PersonGraphQLDto> invitee(
            InvitationGraphQLDto invitation, DataFetchingEnvironment environment) {
        return person(invitation.inviteeUserId(), environment);
    }

    @SchemaMapping(typeName = "Invitation", field = "invitedBy")
    public CompletableFuture<PersonGraphQLDto> invitedBy(
            InvitationGraphQLDto invitation, DataFetchingEnvironment environment) {
        return person(invitation.invitedById(), environment);
    }

    private static CompletableFuture<PersonGraphQLDto> person(Long userId, DataFetchingEnvironment environment) {
        DataLoader<Long, PersonGraphQLDto> loader = environment.getDataLoader(INVITEES_AND_INVITERS);
        return loader.load(userId);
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
