package com.wilton.playground.league.casual.event;

import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.List;
import java.util.UUID;

public record GroupMembershipChangedEvent(
        UUID eventId,
        Long groupId,
        List<MembershipAdded> added,
        List<Long> removedUserIds,
        List<RoleChange> roleChanges,
        Long actorUserId) {

    public GroupMembershipChangedEvent(
            Long groupId,
            List<MembershipAdded> added,
            List<Long> removedUserIds,
            List<RoleChange> roleChanges,
            Long actorUserId) {
        this(UUID.randomUUID(), groupId, added, removedUserIds, roleChanges, actorUserId);
    }

    public record MembershipAdded(Long userId, GroupRole role) {}

    public record RoleChange(Long userId, GroupRole newRole) {}
}
