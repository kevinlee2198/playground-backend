package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Window;

/**
 * Who belongs to a league, a group or an organization. Every change locks the community's row first and reads after, so
 * two changes to the same community come one after the other. A caller that locks something else as well takes the
 * community's lock before it.
 *
 * <p>The only administrator cannot leave, be removed or get another role ({@link LastAdminException}); in a league of an
 * organization they can, because the organization's administrators run it too.
 */
public interface MembershipService {

    /**
     * Makes the account a member without asking whether anybody may. Somebody who is in already stays as they are.
     *
     * @param actorUserId who let them in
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

    /** The active members, for a member. Nobody else gets any. */
    Window<Membership> findMembers(
            Long communityId,
            MemberFilter filter,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks);

    Set<Long> departedVisibleLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal);

    /** The account's active memberships among these communities, by the community's id. */
    Map<Long, Membership> findActive(Collection<Long> communityIds, Long userId);

    /**
     * @param nameContains only members whose name the viewer is shown and contains this, or null
     * @param withoutTeamInSeasonId only members who are on no team of this season of the league, or null
     */
    record MemberFilter(String nameContains, Long withoutTeamInSeasonId) {}
}
