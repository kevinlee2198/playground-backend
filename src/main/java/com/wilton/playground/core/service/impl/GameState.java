package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.ParticipationType;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

record GameState(
        GameStatus status,
        boolean recorded,
        ParticipationType participationType,
        Integer maxTeamSize,
        Map<Long, Set<Long>> playersByTeam,
        Set<Long> singlesPlayers,
        Long viewerId) {

    boolean isSingles() {
        return participationType == ParticipationType.INDIVIDUAL;
    }

    boolean viewerPlays() {
        return singlesPlayers.contains(viewerId)
                || playersByTeam.values().stream().anyMatch(players -> players.contains(viewerId));
    }

    boolean hasRoomOn(Long teamInstanceId) {
        Set<Long> players = playersByTeam.get(teamInstanceId);
        return players != null && (maxTeamSize == null || players.size() < maxTeamSize);
    }

    List<Long> playerIds() {
        Set<Long> players = new HashSet<>(singlesPlayers);
        playersByTeam.values().forEach(players::addAll);
        return List.copyOf(players);
    }
}
