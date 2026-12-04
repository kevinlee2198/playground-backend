package com.wilton.playground.league.casual.event;

import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.List;

public record GroupMembershipChangedEvent(
        Long groupId,
        List<MembershipAdded> added,
        List<Long> removedUserIds,
        List<RoleChange> roleChanges,
        Long actorUserId) {

    public record MembershipAdded(Long userId, GroupRole role) {}

    public record RoleChange(Long userId, GroupRole newRole) {}
}
