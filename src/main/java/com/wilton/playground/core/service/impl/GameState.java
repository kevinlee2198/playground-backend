package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import java.util.List;
import java.util.Map;
import java.util.Set;

record GameState(
        GameStatus status,
        boolean recorded,
        boolean inLeague,
        boolean begun,
        boolean placeOpen,
        ParticipationRule rule,
        Map<Long, SideAthletes> athletesBySide,
        Long viewerId) {

    record SideAthletes(Set<Long> userIds, long count) {}

    boolean isSingles() {
        return rule.isSingles();
    }

    boolean viewerPlays() {
        return athletesBySide.values().stream()
                .anyMatch(athletes -> athletes.userIds().contains(viewerId));
    }

    boolean viewerPlaysOn(Long sideId) {
        SideAthletes athletes = athletesBySide.get(sideId);
        return athletes != null && athletes.userIds().contains(viewerId);
    }

    boolean hasRoomForSingles() {
        return isSingles() && hasRoomForASide();
    }

    boolean hasRoomForATeam() {
        return !isSingles() && hasRoomForASide();
    }

    boolean hasRoomOn(Long sideId) {
        SideAthletes athletes = athletesBySide.get(sideId);
        return !isSingles() && athletes != null && rule.allowsTeamOf(athletes.count() + 1);
    }

    List<Long> athleteUserIds() {
        return athletesBySide.values().stream()
                .flatMap(athletes -> athletes.userIds().stream())
                .distinct()
                .toList();
    }

    private boolean hasRoomForASide() {
        return ParticipationRule.allowsSidesOf(athletesBySide.size() + 1);
    }
}
