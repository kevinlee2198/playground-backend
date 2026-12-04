package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.dto.AcceptInvitationRequest;
import com.wilton.playground.league.shared.service.dto.InvitePreview;
import com.wilton.playground.league.shared.service.dto.SendInvitationsRequest;
import com.wilton.playground.league.shared.service.dto.SendInvitationsResult;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface InvitationService {

    SendInvitationsResult sendInvitations(SendInvitationsRequest request, PlaygroundPrincipal principal);

    Invitation resendInvitation(Long invitationId, PlaygroundPrincipal principal);

    Invitation revokeInvitation(Long invitationId, PlaygroundPrincipal principal);

    Invitation acceptInvitation(AcceptInvitationRequest request, PlaygroundPrincipal principal);

    Invitation declineInvitation(Long invitationId, PlaygroundPrincipal principal);

    Window<Invitation> listForOwner(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            InvitationStatus status,
            Scrollable scrollable,
            PlaygroundPrincipal principal);

    int expireOverdueInvitations(Instant now);

    Optional<InvitePreview> resolveInvite(String token);
}
