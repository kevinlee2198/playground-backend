package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.core.service.GameInviteeResolver.GameInvitees;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import java.util.List;

final class RosterResources {

    static final String GAME_SIDE = "game_side";

    private RosterResources() {}

    static ResourceAttributeEnricher game(GameAuthScope scope, GameOwnership ownership) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                scope.groupId(),
                scope.leagueId());
    }

    static ResourceAttributeEnricher gameWithAthletes(
            GameAuthScope scope, GameOwnership ownership, List<Long> athleteUserIds) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.gameContext(ownership.ownerId(), ownership.editorIds(), athleteUserIds),
                scope.groupId(),
                scope.leagueId());
    }

    static ResourceAttributeEnricher sideOfLeagueTeam(
            GameAuthScope scope, GameOwnership ownership, GameInvitees invitees, Long leagueTeamId) {
        return ResourceAttributeEnrichers.withSideLeagueTeam(
                side(scope, ownership, invitees, List.of(), null), leagueTeamId);
    }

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
                        scope.audience(),
                        memberUserIds,
                        invitees.pendingInviteeIds(),
                        invitees.acceptedInviteeIds(),
                        scope.status().name(),
                        targetUserId,
                        scope.recorded(),
                        scope.linkAccess()),
                scope.groupId(),
                scope.leagueId());
    }
}
