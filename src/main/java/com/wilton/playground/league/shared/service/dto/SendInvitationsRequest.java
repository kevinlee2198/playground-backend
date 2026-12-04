package com.wilton.playground.league.shared.service.dto;

import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.List;

public record SendInvitationsRequest(
        OwnerType ownerType, Long ownerId, List<InvitationRecipient> recipients, MembershipRole role) {}
