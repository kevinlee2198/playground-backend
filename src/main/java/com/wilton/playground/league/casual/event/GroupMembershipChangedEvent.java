package com.wilton.playground.league.casual.event;

import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.List;

/**
 * Emitted whenever membership rows for a group are added, removed, or have their role changed.
 * Consumed by the league module's chat-room sync listener, which mirrors the changes onto the
 * backing {@code CasualGroupChatRoom}'s members (role mapping {@code ADMIN → ADMIN},
 * {@code MEMBER → MEMBER}; Group-owned chats never use {@code ChatRoomRole.OWNER}), and by the
 * notification fan-out (#5 / #6).
 *
 * <p>{@code actorUserId} is the user who caused the change — the inviter / link creator / admin for
 * an add, the admin for a removal or role change, the member themself for a leave. Nullable for
 * system-driven changes. The fan-out never notifies the actor.
 */
public record GroupMembershipChangedEvent(
        Long groupId,
        List<MembershipAdded> added,
        List<Long> removedUserIds,
        List<RoleChange> roleChanges,
        Long actorUserId) {

    public record MembershipAdded(Long userId, GroupRole role) {}

    public record RoleChange(Long userId, GroupRole newRole) {}
}
