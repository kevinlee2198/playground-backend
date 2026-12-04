package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

public interface GroupMembershipService {

    GroupMembership createOrReactivate(Long groupId, Long userId, GroupRole role, Long invitedById);

    GroupMembership addMember(Long groupId, Long userId, GroupRole role, PlaygroundPrincipal principal);

    GroupMembership promoteToGroupAdmin(Long groupId, Long userId, PlaygroundPrincipal principal);

    GroupMembership demoteFromGroupAdmin(Long groupId, Long userId, PlaygroundPrincipal principal);

    GroupMembership removeGroupMember(Long groupId, Long userId, PlaygroundPrincipal principal);

    GroupMembership leaveGroup(Long groupId, PlaygroundPrincipal principal);

    Window<GroupMembership> findMembers(Long groupId, GroupRole role, MembershipState state, Scrollable scrollable);

    Map<Long, GroupMembership> findActiveForUserByGroups(Collection<Long> groupIds, Long userId);

    enum MembershipState {
        ACTIVE,
        DEPARTED
    }
}
