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

/**
 * Who belongs to a league, a group or an organization. Every change locks the community's row first and reads after, so
 * two changes to the same community come one after the other. A caller that locks something else as well takes the
 * community's lock before it.
 */
public interface MembershipService {

    /**
     * Makes the account a member without asking whether anybody may. Somebody who is in already stays as they are.
     */
    Membership join(CommunityKind kind, Long communityId, Long userId, MembershipRole role, Long actorUserId);

    Membership addOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal);

    Membership removeOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal);

    Membership changeRole(Long membershipId, MembershipRole role, PlaygroundPrincipal principal);

    Membership remove(Long membershipId, PlaygroundPrincipal principal);

    Membership leave(CommunityKind kind, Long communityId, PlaygroundPrincipal principal);

    /**
     * Takes the person out of everything, each community in a transaction of its own, also where they are the only
     * administrator: who runs it then is for the caller to settle before. Must not be called inside a transaction.
     */
    void endAllMemberships(Long personId);

    Window<Membership> findMembers(
            Long communityId,
            MemberFilter filter,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks);

    boolean seesDeparted(Long leagueId, PlaygroundPrincipal principal);

    /** The account's active memberships among these communities, by the community's id. */
    Map<Long, Membership> findActive(Collection<Long> communityIds, Long userId);

    record MemberFilter(String nameContains, Long withoutTeamInSeasonId) {}
}
