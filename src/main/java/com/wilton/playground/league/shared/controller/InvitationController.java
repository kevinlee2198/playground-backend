package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.controller.dto.GroupGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.error.GroupArchivedError;
import com.wilton.playground.league.casual.controller.dto.error.InsufficientGroupRoleError;
import com.wilton.playground.league.competition.controller.BatchUserResolver;
import com.wilton.playground.league.competition.controller.dto.LeagueGraphQLDto;
import com.wilton.playground.league.competition.controller.dto.error.InsufficientLeagueRoleError;
import com.wilton.playground.league.competition.controller.dto.error.LeagueArchivedError;
import com.wilton.playground.league.exception.EmailInvitationsUnavailableException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvitationAlreadyRespondedException;
import com.wilton.playground.league.exception.InvitationBatchCapExceededException;
import com.wilton.playground.league.exception.InvitationExpiredException;
import com.wilton.playground.league.exception.InvitationNotFoundException;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InvitationRecipientMismatchException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.controller.dto.AcceptInvitationInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.AcceptInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.DeclineInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InvitationGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.InvitePreviewGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.ResendInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.RevokeInvitationResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.SendInvitationsInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.SendInvitationsResponseGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.error.EmailInvitationsUnavailableError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationAlreadyRespondedError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationBatchCapExceededError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationExpiredError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationNotFoundError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationOwnerArchivedError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationOwnerNotFoundError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationRecipientMismatchError;
import com.wilton.playground.league.shared.controller.dto.error.RateLimitError;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import com.wilton.playground.user.controller.dto.UserGraphQLDto;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.stereotype.Controller;

@Controller
public class InvitationController {

    private static final String EMAIL_INVITATIONS_UNAVAILABLE_MESSAGE =
            "Email invitations are not available yet. Invite existing users by id or share an invite link.";

    private final InvitationService invitationService;
    private final ConversionService conversionService;
    private final PlaygroundUserService playgroundUserService;

    @Autowired
    public InvitationController(
            InvitationService invitationService,
            ConversionService conversionService,
            PlaygroundUserService playgroundUserService) {
        this.invitationService = invitationService;
        this.conversionService = conversionService;
        this.playgroundUserService = playgroundUserService;
    }

    @QueryMapping
    public InvitePreviewGraphQLDto resolveInvite(@Argument String token) {
        return invitationService
                .resolveInvite(token)
                .map(p -> conversionService.convert(p, InvitePreviewGraphQLDto.class))
                .orElse(null);
    }

    @BatchMapping(typeName = "InvitePreview", field = "invitedByUser")
    public Map<InvitePreviewGraphQLDto, UserGraphQLDto> invitedByUser(
            List<InvitePreviewGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        return BatchUserResolver.resolveBatch(
                sources, InvitePreviewGraphQLDto::invitedByUserId, principal, playgroundUserService, conversionService);
    }

    /** One user lookup for the whole batch; order within each preview is preserved, unreadable users are dropped. */
    @BatchMapping(typeName = "InvitePreview", field = "displayAdmins")
    public Map<InvitePreviewGraphQLDto, List<UserGraphQLDto>> displayAdmins(
            List<InvitePreviewGraphQLDto> sources, @ContextValue(required = false) PlaygroundPrincipal principal) {
        Set<Long> userIds = new HashSet<>();
        for (InvitePreviewGraphQLDto source : sources) {
            userIds.addAll(source.displayAdminUserIds());
        }
        Map<Long, UserGraphQLDto> usersById = new HashMap<>();
        if (!userIds.isEmpty()) {
            for (PlaygroundUser user : playgroundUserService.getUsers(userIds, Scrollable.unbounded(), principal)) {
                usersById.put(user.getId(), conversionService.convert(user, UserGraphQLDto.class));
            }
        }
        Map<InvitePreviewGraphQLDto, List<UserGraphQLDto>> result = new HashMap<>();
        for (InvitePreviewGraphQLDto source : sources) {
            List<UserGraphQLDto> admins = new ArrayList<>();
            for (Long userId : source.displayAdminUserIds()) {
                UserGraphQLDto admin = usersById.get(userId);
                if (admin != null) {
                    admins.add(admin);
                }
            }
            result.put(source, admins);
        }
        return result;
    }

    @SchemaMapping(typeName = "League", field = "invitations")
    public Window<InvitationGraphQLDto> leagueInvitations(
            LeagueGraphQLDto league,
            @Argument InvitationStatus status,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return invitations(OwnerType.LEAGUE, league.getId(), league.getOrganizationId(), status, subrange, principal);
    }

    @SchemaMapping(typeName = "Group", field = "invitations")
    public Window<InvitationGraphQLDto> groupInvitations(
            GroupGraphQLDto group,
            @Argument InvitationStatus status,
            ScrollSubrange subrange,
            @ContextValue(required = false) PlaygroundPrincipal principal) {
        return invitations(OwnerType.GROUP, group.getId(), null, status, subrange, principal);
    }

    private Window<InvitationGraphQLDto> invitations(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            InvitationStatus status,
            ScrollSubrange subrange,
            PlaygroundPrincipal principal) {
        Scrollable scrollable = new Scrollable(
                GraphQLScrollUtil.defaultKeysetPosition(subrange),
                GraphQLScrollUtil.defaultLimit(subrange),
                Sort.by("id").descending());
        return invitationService
                .listForOwner(ownerType, ownerId, organizationId, status, scrollable, principal)
                .map(this::toDto);
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object sendInvitations(
            @Argument SendInvitationsInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            SendInvitationsRequest request = conversionService.convert(input, SendInvitationsRequest.class);
            SendInvitationsResult result = invitationService.sendInvitations(request, principal);
            List<InvitationGraphQLDto> dtos = result.invitations().stream()
                    .map(i -> conversionService.convert(i, InvitationGraphQLDto.class))
                    .toList();
            return new SendInvitationsResponseGraphQLDto(dtos, result.skippedDuplicateKeys());
        } catch (InvitationBatchCapExceededException e) {
            return new InvitationBatchCapExceededError(e.getMessage(), e.getSubmittedCount(), e.getMaxCount());
        } catch (EmailInvitationsUnavailableException e) {
            return new EmailInvitationsUnavailableError(EMAIL_INVITATIONS_UNAVAILABLE_MESSAGE);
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
        } catch (RateLimitException e) {
            return RateLimitError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object resendInvitation(
            @Argument Long invitationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Invitation invitation = invitationService.resendInvitation(invitationId, principal);
            return new ResendInvitationResponseGraphQLDto(toDto(invitation));
        } catch (InvitationNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        } catch (InvitationAlreadyRespondedException e) {
            return new InvitationAlreadyRespondedError(e.getMessage(), e.getInvitationId(), e.getCurrentStatus());
        } catch (InvitationExpiredException e) {
            return new InvitationExpiredError(e.getMessage(), e.getInvitationId());
        } catch (LeagueArchivedException e) {
            // The input is an invitation id, so the owner id comes from the exception.
            return new LeagueArchivedError(e.getMessage(), e.getLeagueId());
        } catch (GroupArchivedException e) {
            return new GroupArchivedError(e.getMessage(), e.getGroupId());
        } catch (RateLimitException e) {
            return RateLimitError.from(e);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object revokeInvitation(
            @Argument Long invitationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Invitation invitation = invitationService.revokeInvitation(invitationId, principal);
            return new RevokeInvitationResponseGraphQLDto(toDto(invitation));
        } catch (InvitationNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InsufficientLeagueRoleException e) {
            return new InsufficientLeagueRoleError(e.getMessage(), e.getLeagueId());
        } catch (InsufficientGroupRoleException e) {
            return new InsufficientGroupRoleError(e.getMessage(), e.getGroupId());
        } catch (InvitationAlreadyRespondedException e) {
            return new InvitationAlreadyRespondedError(e.getMessage(), e.getInvitationId(), e.getCurrentStatus());
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object acceptInvitation(
            @Argument AcceptInvitationInputGraphQLDto input, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Invitation invitation = invitationService.acceptInvitation(
                    new AcceptInvitationRequest(input.invitationId(), input.token()), principal);
            return new AcceptInvitationResponseGraphQLDto(toDto(invitation));
        } catch (InvitationNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InvitationAlreadyRespondedException e) {
            return new InvitationAlreadyRespondedError(e.getMessage(), e.getInvitationId(), e.getCurrentStatus());
        } catch (InvitationExpiredException e) {
            return new InvitationExpiredError(e.getMessage(), e.getInvitationId());
        } catch (InvitationRecipientMismatchException e) {
            return new InvitationRecipientMismatchError(e.getMessage());
        } catch (LeagueArchivedException e) {
            // Fixed copy, no owner id: the recipient may not be able to read the owner (A2a D6).
            return InvitationOwnerArchivedError.forOwner(OwnerType.LEAGUE);
        } catch (GroupArchivedException e) {
            return InvitationOwnerArchivedError.forOwner(OwnerType.GROUP);
        }
    }

    @PreAuthorize("isAuthenticated()")
    @MutationMapping
    public Object declineInvitation(
            @Argument Long invitationId, @AuthenticationPrincipal PlaygroundPrincipal principal) {
        try {
            Invitation invitation = invitationService.declineInvitation(invitationId, principal);
            return new DeclineInvitationResponseGraphQLDto(toDto(invitation));
        } catch (InvitationNotFoundException e) {
            return new InvitationNotFoundError(e.getMessage());
        } catch (InvitationAlreadyRespondedException e) {
            return new InvitationAlreadyRespondedError(e.getMessage(), e.getInvitationId(), e.getCurrentStatus());
        } catch (InvitationExpiredException e) {
            return new InvitationExpiredError(e.getMessage(), e.getInvitationId());
        } catch (InvitationRecipientMismatchException e) {
            return new InvitationRecipientMismatchError(e.getMessage());
        }
    }

    private InvitationGraphQLDto toDto(Invitation invitation) {
        return conversionService.convert(invitation, InvitationGraphQLDto.class);
    }
}
