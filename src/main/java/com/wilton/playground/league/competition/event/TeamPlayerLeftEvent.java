package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import java.util.UUID;

/** Somebody is off a team, whoever took them off. Without an account the user is null. */
public record TeamPlayerLeftEvent(
        UUID eventId, Long leagueId, Long teamId, Long teamPlayerId, Long userId, Long actorUserId) {

    public TeamPlayerLeftEvent(Long leagueId, LeagueTeamPlayer player, Long actorUserId) {
        this(UUID.randomUUID(), leagueId, player.getTeamId(), player.getId(), player.getUserId(), actorUserId);
    }
}
