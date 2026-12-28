package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

record GameState(
        GameStatus status,
        boolean recorded,
        boolean placeOpen,
        ParticipationRule rule,
        Map<Long, Set<Long>> playersByTeam,
        Set<Long> singlesPlayers,
        long singlesSides,
        Long viewerId) {

    boolean isSingles() {
        return rule.isSingles();
    }

    boolean viewerPlays() {
        return singlesPlayers.contains(viewerId)
                || playersByTeam.values().stream().anyMatch(players -> players.contains(viewerId));
    }

    boolean hasRoomForSingles() {
        return isSingles() && ParticipationRule.allowsSidesOf(singlesSides + 1);
    }

    boolean hasRoomForATeam() {
        return !isSingles() && ParticipationRule.allowsSidesOf(playersByTeam.size() + 1);
    }

    boolean hasRoomOn(Long teamInstanceId) {
        Set<Long> players = playersByTeam.get(teamInstanceId);
        return players != null && rule.allowsTeamOf(players.size() + 1);
    }

    List<Long> playerIds() {
        Set<Long> players = new HashSet<>(singlesPlayers);
        playersByTeam.values().forEach(players::addAll);
        return List.copyOf(players);
    }
}
