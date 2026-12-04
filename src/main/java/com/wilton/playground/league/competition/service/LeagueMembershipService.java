package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface LeagueMembershipService {

    LeagueMembership createOrReactivate(Long leagueId, Long userId, LeagueRole role, Long invitedById);

    LeagueMembership addMember(Long leagueId, Long userId, LeagueRole role, PlaygroundPrincipal principal);

    LeagueMembership promoteToAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership demoteFromAdmin(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership removeMember(Long leagueId, Long userId, PlaygroundPrincipal principal);

    LeagueMembership leaveLeague(Long leagueId, PlaygroundPrincipal principal);

    Window<LeagueMembership> findMembers(
            Long leagueId,
            LeagueRole role,
            MembershipState state,
            Scrollable scrollable,
            PlaygroundPrincipal principal);

    Set<Long> departedVisibleLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal);

    Map<Long, LeagueMembership> findActiveForUserByLeagues(Collection<Long> leagueIds, Long userId);

    enum MembershipState {
        ACTIVE,
        DEPARTED
    }
}
