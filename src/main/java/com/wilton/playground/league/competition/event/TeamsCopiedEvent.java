package com.wilton.playground.league.competition.event;

import java.util.List;
import java.util.UUID;

/** Teams were made anew in another season. Holds one place of each account on them. */
public record TeamsCopiedEvent(UUID eventId, Long leagueId, List<CopiedPlayer> players, Long copiedById) {

    public TeamsCopiedEvent(Long leagueId, List<CopiedPlayer> players, Long copiedById) {
        this(UUID.randomUUID(), leagueId, players, copiedById);
    }

    public record CopiedPlayer(Long userId, Long teamPlayerId) {}
}
