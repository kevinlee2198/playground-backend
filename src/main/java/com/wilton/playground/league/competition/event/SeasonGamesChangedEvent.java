package com.wilton.playground.league.competition.event;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An organizer changed games of a season in one act. The games have no event of their own, so that each person hears of
 * the act once.
 *
 * @param gameIdsByUserId whom it concerns, each with their own games; the games are gone when they were taken back
 */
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
