package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import java.util.List;
import java.util.Map;
import java.util.Set;

record GameState(
        GameStatus status,
        boolean recorded,
        boolean placeOpen,
        ParticipationRule rule,
        Map<Long, Set<Long>> playersBySide,
        Long viewerId) {

    boolean isSingles() {
        return rule.isSingles();
    }

    boolean viewerPlays() {
        return playersBySide.values().stream().anyMatch(players -> players.contains(viewerId));
    }

    boolean hasRoomForSingles() {
        return isSingles() && hasRoomForASide();
    }

    boolean hasRoomForATeam() {
        return !isSingles() && hasRoomForASide();
    }

    boolean hasRoomOn(Long teamInstanceId) {
        Set<Long> players = playersBySide.get(teamInstanceId);
        return !isSingles() && players != null && rule.allowsTeamOf(players.size() + 1);
    }

    List<Long> playerIds() {
        return playersBySide.values().stream().flatMap(Set::stream).distinct().toList();
    }

    private boolean hasRoomForASide() {
        return ParticipationRule.allowsSidesOf(playersBySide.size() + 1);
    }
}
