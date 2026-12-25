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
        if (stops(scope, ownership, callerId)) {
            throw new AccessDeniedException(denyMessage);
        }
    }

    boolean stops(GameAuthScope scope, GameOwnership ownership, Long callerId) {
        if (callerId.equals(ownership.ownerId()) || ownership.editorIds().contains(callerId)) {
            return false;
        }
        Set<Long> organizers = new HashSet<>(gameParentAdmins.adminIds(scope.leagueId(), scope.groupId()));
        if (organizers.contains(callerId)) {
            return false;
        }
        organizers.addAll(ownership.editorIds());
        if (ownership.ownerId() != null) {
            organizers.add(ownership.ownerId());
        }
        return !followService.blockedAmong(Set.of(callerId), organizers).isEmpty();
    }
}
