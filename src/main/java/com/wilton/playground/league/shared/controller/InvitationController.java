package com.wilton.playground.league.shared.controller;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.exception.InvitationAlreadyRespondedException;
import com.wilton.playground.league.exception.InvitationBatchCapExceededException;
import com.wilton.playground.league.exception.InvitationExpiredException;
import com.wilton.playground.league.exception.InvitationNotFoundException;
import com.wilton.playground.league.exception.InvitationOwnerNotFoundException;
import com.wilton.playground.league.exception.InvitationRecipientMismatchException;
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
import com.wilton.playground.league.shared.controller.dto.error.InvitationAlreadyRespondedError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationBatchCapExceededError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationExpiredError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationNotFoundError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationOwnerNotFoundError;
import com.wilton.playground.league.shared.controller.dto.error.InvitationRecipientMismatchError;
import com.wilton.playground.league.shared.controller.dto.error.RateLimitError;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.service.InvitationService;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;

@Controller
public class InvitationController {

    private final InvitationService invitationService;
    private final ConversionService conversionService;

    @Autowired
    public InvitationController(InvitationService invitationService, ConversionService conversionService) {
        this.invitationService = invitationService;
        this.conversionService = conversionService;
    }

    @QueryMapping
    public InvitePreviewGraphQLDto resolveInvite(@Argument String token) {
        return invitationService
                .resolveInvite(token)
                .map(p -> conversionService.convert(p, InvitePreviewGraphQLDto.class))
                .orElse(null);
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
        } catch (InvitationOwnerNotFoundException e) {
            return new InvitationOwnerNotFoundError(e.getMessage(), e.getOwnerType(), e.getOwnerId());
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
        } catch (InvitationAlreadyRespondedException e) {
            return new InvitationAlreadyRespondedError(e.getMessage(), e.getInvitationId(), e.getCurrentStatus());
        } catch (InvitationExpiredException e) {
            return new InvitationExpiredError(e.getMessage(), e.getInvitationId());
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
        }
    }

    private InvitationGraphQLDto toDto(Invitation invitation) {
        return conversionService.convert(invitation, InvitationGraphQLDto.class);
    }
}
