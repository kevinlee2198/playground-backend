package com.wilton.playground.league.casual.event;

import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.List;

/**
 * Emitted whenever membership rows for a group are added, removed, or have their role changed.
 * Consumed by the notification module's chat-room sync listener (PR 11) which mirrors the changes
 * onto the backing {@code CasualGroupChatRoom}'s members. Role mapping: {@code ADMIN → ADMIN},
 * {@code MEMBER → MEMBER}; Group-owned chats never use {@code ChatRoomRole.OWNER}.
 */
public record GroupMembershipChangedEvent(
        Long groupId, List<MembershipAdded> added, List<Long> removedUserIds, List<RoleChange> roleChanges) {

    public record MembershipAdded(Long userId, GroupRole role) {}

    public record RoleChange(Long userId, GroupRole newRole) {}
}
