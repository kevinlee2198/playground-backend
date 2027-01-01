package com.wilton.playground.league.competition.event;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record SeasonGamesChangedEvent(
        UUID eventId,
        Long seasonId,
        GamesChange change,
        Map<Long, List<Long>> gameIdsByUserId,
        Long changedById,
        String reason,
        LocalDate toDate) {

    public SeasonGamesChangedEvent(
            Long seasonId,
            GamesChange change,
            Map<Long, List<Long>> gameIdsByUserId,
            Long changedById,
            String reason,
            LocalDate toDate) {
        this(UUID.randomUUID(), seasonId, change, gameIdsByUserId, changedById, reason, toDate);
    }
}
