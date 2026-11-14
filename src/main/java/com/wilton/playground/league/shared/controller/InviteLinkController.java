package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.controller.dto.error.InvalidInputError;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.InsufficientGroupRoleError;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InviteLinkExhaustedException;
import com.wilton.playground.league.exception.InviteLinkExpiredException;
import com.wilton.playground.league.exception.InviteLinkNotFoundException;
import com.wilton.playground.league.exception.InviteLinkRevokedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.controller.dto.CreateInviteLinkInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.CreateInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InviteLinkGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RedeemInviteLinkInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RedeemInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RevokeInviteLinkResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.error.InvitationOwnerArchivedError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationOwnerNotFoundError;
import com.wilton.playground.league.shared.controller.dto.error.InviteLinkExhaustedError;
import com.wilton.playground.league.shared.controller.dto.error.InviteLinkExpiredError;
import com.wilton.playground.league.shared.controller.dto.error.InviteLinkNotFoundError;
import com.wilton.playground.league.shared.controller.dto.error.InviteLinkRevokedError;
import com.wilton.playground.league.shared.controller.dto.error.RateLimitError;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.InviteLinkService;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.ContextValue;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;

@Controller
public class InviteLinkController {

    private final InviteLinkService inviteLinkService;
    private final ConversionService conversionService;

    @Autowired
    public InviteLinkController(InviteLinkService inviteLinkService, ConversionService conversionService) {
        this.inviteLinkService = inviteLinkService;
        this.conversionService = conversionService;
    }

    @SchemaMapping(typeName = "League", field = "inviteLinks")
    public Window<InviteLinkGraphQLDto> leagueInviteLinks(
            LeagueGraphQLDto league,
            @Argument Boolean includeInactive,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return inviteLinks(
                OwnerType.LEAGUE, league.getId(), league.getOrganizationId(), includeInactive, subrange, principal);
    }

    @SchemaMapping(typeName = "Group", field = "inviteLinks")
    public Window<InviteLinkGraphQLDto> groupInviteLinks(
            GroupGraphQLDto group,
            @Argument Boolean includeInactive,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return inviteLinks(OwnerType.GROUP, group.getId(), null, includeInactive, subrange, principal);
    }

    /** {@code includeInactive} defaults to false in the schema; an explicit null reads the same. */
    private Window<InviteLinkGraphQLDto> inviteLinks(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            Boolean includeInactive,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal) {
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                Sort.by("id").descending());
        return inviteLinkService
                .listForOwner(
                        ownerType, ownerId, organizationId, Boolean.TRUE.equals(includeInactive), scrollable, principal)
                .map(this::toDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object createInviteLink(
            @Argument CreateInviteLinkInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            CreateInviteLinkRequest request = conversionService.convert(input, CreateInviteLinkRequest.class);
            CreateInviteLinkResult result = inviteLinkService.createInviteLink(request, principal);
            return new CreateInviteLinkResponseGraphQLDto(toDto(result.inviteLink()), result.plaintextToken());
        } catch (InvitationOwnerNotFoundException e) {
            return new InvitationOwnerNotFoundError(e.getMessage(), e.getOwnerType(), e.getOwnerId());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        } catch (LeagueArchivedException e) {
            return new LeagueArchivedError(e.getMessage(), input.owner().leagueId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), input.owner().groupId());
        } catch (InvalidInputException e) {
            return InvalidInputError.from(e);
        } catch (RateLimitException e) {
            return RateLimitError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object revokeInviteLink(@Argument Long linkId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            InviteLink link = inviteLinkService.revokeInviteLink(linkId, principal);
            return new RevokeInviteLinkResponseGraphQLDto(toDto(link));
        } catch (InviteLinkNotFoundException e) {
            return new InviteLinkNotFoundError(e.getMessage());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object redeemInviteLink(
            @Argument RedeemInviteLinkInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            RedeemInviteLinkResult result = inviteLinkService.redeemInviteLink(input.token(), principal);
            return new RedeemInviteLinkResponseGraphQLDto(toDto(result.inviteLink()), result.alreadyMember());
        } catch (InviteLinkNotFoundException e) {
            return new InviteLinkNotFoundError(e.getMessage());
        } catch (InviteLinkExhaustedException e) {
            return new InviteLinkExhaustedError(e.getMessage(), e.getLinkId());
        } catch (InviteLinkRevokedException e) {
            return new InviteLinkRevokedError(e.getMessage(), e.getLinkId());
        } catch (InviteLinkExpiredException e) {
            return new InviteLinkExpiredError(e.getMessage(), e.getLinkId());
        } catch (LeagueArchivedException e) {
            // Fixed copy, no owner id: a link holder may be anyone (A2a D6).
            return InvitationOwnerArchivedError.forOwner(OwnerType.LEAGUE);
        } catch (GroupArchivedException e) {
            return InvitationOwnerArchivedError.forOwner(OwnerType.GROUP);
        }
    }

    private InviteLinkGraphQLDto toDto(InviteLink link) {
        return conversionService.convert(link, InviteLinkGraphQLDto.class);
    }
}
