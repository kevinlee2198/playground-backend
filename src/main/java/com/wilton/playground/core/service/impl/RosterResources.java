package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import java.util.List;

final class RosterResources {

    static final String GAME_SIDE = "game_side";

    private RosterResources() {}

    static ResourceAttributeEnricher side(
            GameAuthScope scope,
            GameOwnership ownership,
            GameInvitees invitees,
            List<Long> memberUserIds,
            Long targetUserId) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.gameSideContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        scope.visibility(),
                        memberUserIds,
                        invitees.pendingInviteeIds(),
                        invitees.acceptedInviteeIds(),
                        scope.status().name(),
                        targetUserId,
                        scope.recorded()),
                scope.groupId(),
                scope.leagueId());
    }
}
