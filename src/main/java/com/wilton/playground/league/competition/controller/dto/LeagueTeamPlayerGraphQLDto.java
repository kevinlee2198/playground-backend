package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;

/**
 * Equality is identity, not the record's value equality: this DTO is a {@code @BatchMapping} key reachable from
 * {@code gameEvents}, and two pushes of the same row on one subscription must not share a cached {@code person}.
 */
public record LeagueTeamPlayerGraphQLDto(
        Long id, Long teamId, Long personId, Long userId, String typedName, boolean captain, String givenNumber) {

    public static LeagueTeamPlayerGraphQLDto of(LeagueTeamPlayer player) {
        return new LeagueTeamPlayerGraphQLDto(
                player.getId(),
                player.getTeamId(),
                player.getPerson().getId(),
                player.getUserId(),
                player.getPerson().getName(),
                player.isCaptain() && player.getEndedAt() == null,
                player.getNumber());
    }

    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
