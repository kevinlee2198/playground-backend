package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.Membership;
import java.util.List;
import org.springframework.data.domain.Window;

public interface InvitationService {

    InvitedPeople invite(CommunityKind kind, Long communityId, List<Long> userIds, PlaygroundPrincipal principal);

    Community accept(Long invitationId, PlaygroundPrincipal principal);

    void decline(Long invitationId, PlaygroundPrincipal principal);

    void revoke(Long invitationId, PlaygroundPrincipal principal);

    Window<Invitation> findMine(Scrollable scrollable, PlaygroundPrincipal principal);

    Window<Invitation> findOpen(Long communityId, Scrollable scrollable, PlaygroundPrincipal principal);

    record InvitedPeople(List<Membership> members, List<Invitation> invitations, List<Long> notInvited) {}
}
