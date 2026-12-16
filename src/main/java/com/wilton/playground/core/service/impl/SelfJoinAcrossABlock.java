package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.user.service.FollowService;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
class SelfJoinAcrossABlock {

    private final FollowService followService;
    private final GameParentAdmins gameParentAdmins;

    @Autowired
    SelfJoinAcrossABlock(FollowService followService, GameParentAdmins gameParentAdmins) {
        this.followService = followService;
        this.gameParentAdmins = gameParentAdmins;
    }

    void refuse(GameAuthScope scope, GameOwnership ownership, Long callerId, String denyMessage) {
        if (callerId.equals(ownership.ownerId()) || ownership.editorIds().contains(callerId)) {
            return;
        }
        Set<Long> organizers = new HashSet<>(gameParentAdmins.adminIds(scope.leagueId(), scope.groupId()));
        if (organizers.contains(callerId)) {
            return;
        }
        organizers.addAll(ownership.editorIds());
        if (ownership.ownerId() != null) {
            organizers.add(ownership.ownerId());
        }
        if (!followService.blockedAmong(Set.of(callerId), organizers).isEmpty()) {
            throw new AccessDeniedException(denyMessage);
        }
    }
}
