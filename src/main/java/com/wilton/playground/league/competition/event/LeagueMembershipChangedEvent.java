package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.List;

/**
 * Emitted whenever membership rows for a league are added, removed, or have their role changed.
 * Consumed by the notification module's chat-room sync listener (PR 11) which mirrors the changes
 * onto the backing {@code LeagueChatRoom}'s members. Role mapping: {@code ADMIN → ADMIN},
 * {@code MEMBER → MEMBER}; League-owned chats never use {@code ChatRoomRole.OWNER}.
 */
public record LeagueMembershipChangedEvent(
        Long leagueId, List<MembershipAdded> added, List<Long> removedUserIds, List<RoleChange> roleChanges) {

    public record MembershipAdded(Long userId, LeagueRole role) {}

    public record RoleChange(Long userId, LeagueRole newRole) {}
}
