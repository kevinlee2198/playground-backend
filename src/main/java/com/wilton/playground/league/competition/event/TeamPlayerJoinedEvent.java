package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import java.util.UUID;

/** Somebody came onto a team, or became its first captain by its link. Without an account the user is null. */
public record TeamPlayerJoinedEvent(
        UUID eventId, Long leagueId, Long teamId, Long teamPlayerId, Long userId, boolean captain, Long actorUserId) {

    public TeamPlayerJoinedEvent(Long leagueId, LeagueTeamPlayer player, Long actorUserId) {
        this(
                UUID.randomUUID(),
                leagueId,
                player.getTeamId(),
                player.getId(),
                player.getUserId(),
                player.isCaptain(),
                actorUserId);
    }
}
