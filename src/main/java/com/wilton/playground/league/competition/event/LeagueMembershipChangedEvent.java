package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.List;
import java.util.UUID;

public record LeagueMembershipChangedEvent(
        UUID eventId,
        Long leagueId,
        List<MembershipAdded> added,
        List<Long> removedUserIds,
        List<RoleChange> roleChanges,
        Long actorUserId) {

    public LeagueMembershipChangedEvent(
            Long leagueId,
            List<MembershipAdded> added,
            List<Long> removedUserIds,
            List<RoleChange> roleChanges,
            Long actorUserId) {
        this(UUID.randomUUID(), leagueId, added, removedUserIds, roleChanges, actorUserId);
    }

    public record MembershipAdded(Long userId, LeagueRole role) {}

    public record RoleChange(Long userId, LeagueRole newRole) {}
}
