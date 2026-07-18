package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface LeagueMembershipService {

    /**
     * Invitation-acceptance path (via {@code LeagueMembershipFacade}) and the authorized {@link
     * #addMember} path both funnel through here. Creates a new active row, or reactivates an
     * existing {@code DEPARTED} one (requirements §3.8). Emits {@code LeagueMembershipChangedEvent}
     * with a single {@code added} entry.
     *
     * <p><b>Performs no authorization</b> — the invitee accepting their own invitation is not a
     * league admin. Callers adding a member on someone else's behalf must use {@link #addMember},
     * which gates on the Cerbos {@code add} rule first.
     */
    LeagueMembership createOrReactivate(Long leagueId, Long userId, LeagueRole role, Long invitedById);

    /**
     * Admin "direct add" path behind the {@code addLeagueMember} mutation. Authorizes the caller as
     * a league admin (Cerbos {@code add} on {@code league_membership}) before delegating to {@link
     * #createOrReactivate}. Distinct from {@code createOrReactivate} so the invitation-accept flow
     * (self-join via token) keeps bypassing the admin check.
     */
    LeagueMembership addMember(Long leagueId, Long userId, LeagueRole role, PlaygroundPrincipal principal);

    LeagueMembership promoteToAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership demoteFromAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership removeMember(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership leaveLeague(Long leagueId, PlaygroundPrincipal principal);

    /** Paginated member roster filtered by role + active/departed state. */
    Window<LeagueMembership> findMembers(Long leagueId, LeagueRole role, MembershipState state, Scrollable scrollable);

    /**
     * Batch lookup: for each league id, return the current principal's active membership row (if
     * any). Returns a map keyed by leagueId.
     */
    Map<Long, LeagueMembership> findActiveForUserByLeagues(Collection<Long> leagueIds, Long userId);

    enum MembershipState {
        ACTIVE,
        DEPARTED
    }
}
