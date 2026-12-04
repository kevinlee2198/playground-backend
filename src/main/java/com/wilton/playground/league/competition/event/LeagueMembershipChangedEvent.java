package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.List;

public record LeagueMembershipChangedEvent(
        Long leagueId,
        List<MembershipAdded> added,
        List<Long> removedUserIds,
        List<RoleChange> roleChanges,
        Long actorUserId) {

    public record MembershipAdded(Long userId, LeagueRole role) {}

    public record RoleChange(Long userId, LeagueRole newRole) {}
}
