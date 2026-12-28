package com.wilton.playground.league.competition.event;

import java.util.UUID;

public record LeagueArchivedEvent(UUID eventId, Long leagueId, Long archivedById, int cancelledGameCount) {

    public LeagueArchivedEvent(Long leagueId, Long archivedById, int cancelledGameCount) {
        this(UUID.randomUUID(), leagueId, archivedById, cancelledGameCount);
    }
}
