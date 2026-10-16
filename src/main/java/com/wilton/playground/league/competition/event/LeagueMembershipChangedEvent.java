package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.List;

/**
 * Emitted whenever membership rows for a league are added, removed, or have their role changed.
 * Consumed by the league module's chat-room sync listener, which mirrors the changes onto the
 * backing {@code LeagueChatRoom}'s members (role mapping {@code ADMIN → ADMIN},
 * {@code MEMBER → MEMBER}; League-owned chats never use {@code ChatRoomRole.OWNER}), and by the
 * notification fan-out (#5 / #6).
 *
 * <p>{@code actorUserId} is the user who caused the change — the inviter / link creator / admin for
 * an add, the admin for a removal or role change, the member themself for a leave. Nullable for
 * system-driven changes. The fan-out never notifies the actor.
 */
public record LeagueMembershipChangedEvent(
        Long leagueId,
        List<MembershipAdded> added,
        List<Long> removedUserIds,
        List<RoleChange> roleChanges,
        Long actorUserId) {

    public record MembershipAdded(Long userId, LeagueRole role) {}

    public record RoleChange(Long userId, LeagueRole newRole) {}
}
