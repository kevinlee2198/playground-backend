package com.wilton.playground.league.shared.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Window;

public interface MembershipService {

    /** Makes the account a member without asking whether anybody may. */
    Membership join(CommunityKind kind, Long communityId, Long userId, MembershipRole role, Long actorUserId);

    Membership addTypedName(
            CommunityKind kind, Long communityId, String name, UUID requestId, PlaygroundPrincipal principal);

    Membership createTypedNameUnchecked(Long communityId, String name, UUID requestId, Long actorUserId);

    Membership rename(Long membershipId, String name, PlaygroundPrincipal principal);

    Membership changeRole(Long membershipId, MembershipRole role, PlaygroundPrincipal principal);

    Membership remove(Long membershipId, PlaygroundPrincipal principal);

    /** The typed name becomes the caller's account, with everything that was played under it. */
    Membership claim(Long membershipId, PlaygroundPrincipal principal);

    /** The typed name that an account took has no account again. */
    Membership release(Long membershipId, PlaygroundPrincipal principal);

    Membership leave(CommunityKind kind, Long communityId, PlaygroundPrincipal principal);

    /**
     * Takes the person out of everything, each community in a transaction of its own, also where they are the only
     * administrator: who runs it then is for the caller to settle before.
     */
    void endAllMemberships(Long personId);

    Window<Membership> findMembers(
            Long communityId,
            MemberFilter filter,
            Scrollable scrollable,
            PlaygroundPrincipal principal,
            BlockedUserContext viewersBlocks);

    /** The members with an account, without these accounts. The caller has checked that the viewer may know them. */
    Window<Membership> findMembersWithAccountExcept(Long communityId, Set<Long> userIds, Scrollable scrollable);

    Set<Long> findReadableLists(Collection<Long> communityIds, PlaygroundPrincipal principal);

    /** Who is a member now, of these persons. A typed name that an account took finds the account. */
    List<Membership> findActive(Collection<Long> communityIds, Collection<Long> personIds);

    Map<Long, Membership> findActive(Collection<Long> communityIds, Long userId);

    /** The typed names these accounts took in these communities, as far as the viewer may release them. */
    List<Membership> findNamesToGiveBack(
            Collection<Long> communityIds, Collection<Long> userIds, PlaygroundPrincipal principal);

    /** These typed names, taken or given back, by id. Without those whose list of members the viewer may not read. */
    Map<Long, Membership> findReadableNames(Collection<Long> membershipIds, PlaygroundPrincipal principal);

    record MemberFilter(String nameContains, Long withoutTeamInSeasonId) {}
}
