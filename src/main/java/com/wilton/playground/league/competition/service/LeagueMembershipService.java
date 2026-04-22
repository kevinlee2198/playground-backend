package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface LeagueMembershipService {

    /**
     * Primary path used by invitation acceptance (via {@code LeagueMembershipFacade}). Creates a
     * new active row, or reactivates an existing {@code DEPARTED} one (requirements §3.8). Emits
     * {@code LeagueMembershipChangedEvent} with a single {@code added} entry.
     */
    LeagueMembership createOrReactivate(Long leagueId, Long userId, LeagueRole role, Long invitedById);

    LeagueMembership promoteToAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership demoteFromAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership removeMember(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership leaveLeague(Long leagueId, PlaygroundPrincipal principal);

    List<LeagueMembership> findActiveByLeague(Long leagueId);

    Optional<LeagueMembership> findActive(Long leagueId, Long userId);

    /** Paginated member roster filtered by role + active/departed state. */
    Window<LeagueMembership> findMembers(Long leagueId, LeagueRole role, MembershipState state, Scrollable scrollable);

    /**
     * Batch lookup: for each league id, return the current principal's active membership row (if
     * any). Returns a map keyed by leagueId.
     */
    java.util.Map<Long, LeagueMembership> findActiveForUserByLeagues(Collection<Long> leagueIds, Long userId);

    enum MembershipState {
        ACTIVE,
        DEPARTED
    }
}
