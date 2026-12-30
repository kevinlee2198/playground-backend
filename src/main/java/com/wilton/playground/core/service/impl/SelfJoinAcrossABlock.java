package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.user.service.FollowService;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class SelfJoinAcrossABlock {

    private final FollowService followService;
    private final GameParentAdmins gameParentAdmins;
    private final GameCommunityAccessLookup communityAccessLookup;

    @Autowired
    SelfJoinAcrossABlock(
            FollowService followService,
            GameParentAdmins gameParentAdmins,
            GameCommunityAccessLookup communityAccessLookup) {
        this.followService = followService;
        this.gameParentAdmins = gameParentAdmins;
        this.communityAccessLookup = communityAccessLookup;
    }

    boolean stops(GameAuthScope scope, GameOwnership ownership, PlaygroundPrincipal caller) {
        if (caller == null) {
            return false;
        }
        Long callerId = caller.id();
        if (callerId.equals(ownership.ownerId()) || ownership.editorIds().contains(callerId)) {
            return false;
        }
        if (scope.groupId() != null
                && communityAccessLookup.load(caller).memberGroupIds().contains(scope.groupId())) {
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
