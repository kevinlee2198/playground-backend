package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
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
            GameAuthScope scope,
            GameOwnership ownership,
            List<Long> placeUserIds,
            boolean resultConfirmed,
            Long leagueTeamId) {
        return ResourceAttributeEnrichers.withSideLeagueTeam(
                side(scope, ownership, placeUserIds, List.of(), resultConfirmed, null), leagueTeamId);
    }

    static ResourceAttributeEnricher side(
            GameAuthScope scope,
            GameOwnership ownership,
            List<Long> placeUserIds,
            List<Long> memberUserIds,
            boolean resultConfirmed,
            Long targetUserId) {
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.gameSideContext(
                        ownership.ownerId(),
                        ownership.editorIds(),
                        scope.audience(),
                        memberUserIds,
                        placeUserIds,
                        resultConfirmed,
                        targetUserId,
                        scope.recorded(),
                        scope.linkAccess()),
                scope.groupId(),
                scope.leagueId());
    }
}
