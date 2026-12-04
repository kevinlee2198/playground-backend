package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.InviteLink;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkRequest;
import com.wilton.playground.league.shared.service.dto.CreateInviteLinkResult;
import com.wilton.playground.league.shared.service.dto.RedeemInviteLinkResult;
import org.springframework.data.domain.Window;

public interface InviteLinkService {

    CreateInviteLinkResult createInviteLink(CreateInviteLinkRequest request, PlaygroundPrincipal principal);

    InviteLink revokeInviteLink(Long linkId, PlaygroundPrincipal principal);

    RedeemInviteLinkResult redeemInviteLink(String token, PlaygroundPrincipal principal);

    Window<InviteLink> listForOwner(
            OwnerType ownerType,
            Long ownerId,
            Long organizationId,
            boolean includeInactive,
            Scrollable scrollable,
            PlaygroundPrincipal principal);
}
