package com.wilton.playground.league.shared.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.service.GroupService;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Whether the principal may read the League or Group that owns an invitation. An invitee can read
 * their own invitation without being able to read its owner (e.g. an UNLISTED league they have not
 * joined), so any path that would reveal the owner — its id in a role error, or the owner itself —
 * checks this first. A missing owner is unreadable.
 */
@Component
public class InvitationOwnerReadGate {

    private final LeagueService leagueService;
    private final GroupService groupService;

    @Autowired
    public InvitationOwnerReadGate(LeagueService leagueService, GroupService groupService) {
        this.leagueService = leagueService;
        this.groupService = groupService;
    }

    public boolean isReadable(OwnerType ownerType, Long ownerId, PlaygroundPrincipal principal) {
        if (ownerType == OwnerType.LEAGUE) {
            return leagueService.readableLeagueIds(Set.of(ownerId), principal).contains(ownerId);
        }
        return groupService.findReadableByIds(List.of(ownerId), principal).containsKey(ownerId);
    }
}
