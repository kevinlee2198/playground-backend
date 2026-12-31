package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import java.util.UUID;

public record TeamPlayerChanged(
        UUID eventId, Change change, Long leagueId, Long teamId, Long teamPlayerId, Long userId, Long actorUserId) {

    public enum Change {
        JOINED,
        JOINED_AS_CAPTAIN,
        LEFT
    }

    public static TeamPlayerChanged joined(Long leagueId, LeagueTeamPlayer player, Long actorUserId) {
        return of(player.isCaptain() ? Change.JOINED_AS_CAPTAIN : Change.JOINED, leagueId, player, actorUserId);
    }

    public static TeamPlayerChanged left(Long leagueId, LeagueTeamPlayer player, Long actorUserId) {
        return of(Change.LEFT, leagueId, player, actorUserId);
    }

    private static TeamPlayerChanged of(Change change, Long leagueId, LeagueTeamPlayer player, Long actorUserId) {
        return new TeamPlayerChanged(
                UUID.randomUUID(),
                change,
                leagueId,
                player.getTeamId(),
                player.getId(),
                player.getUserId(),
                actorUserId);
    }
}
