package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface MembershipService {

    Membership join(CommunityKind kind, Long communityId, Long userId, MembershipRole role, Long actorUserId);

    Membership addOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal);

    Membership removeOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal);

    Membership changeRole(Long membershipId, MembershipRole role, PlaygroundPrincipal principal);

    Membership remove(Long membershipId, PlaygroundPrincipal principal);

    Membership leave(CommunityKind kind, Long communityId, PlaygroundPrincipal principal);

    void endAllMemberships(Long personId);

    Window<Membership> findMembers(
            Long communityId,
            MemberFilter filter,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks);

    boolean seesDeparted(Long leagueId, PlaygroundPrincipal principal);

    Map<Long, Membership> findActive(Collection<Long> communityIds, Long userId);

    record MemberFilter(String nameContains, Long withoutTeamInSeasonId) {}
}
