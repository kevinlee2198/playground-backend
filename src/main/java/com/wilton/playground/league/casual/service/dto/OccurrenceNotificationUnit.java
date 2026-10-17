package com.wilton.playground.league.casual.service.dto;

import java.time.LocalDate;

/**
 * One occurrence due a scheduled notification (#12 / #13). Unmaterialized occurrences are found by
 * expanding ACTIVE series; materialized ones by their game, whatever the series' status and however
 * far the game moved from its source date. Both claim on the occurrence, so a send before
 * materialization is not repeated after it.
 */
public sealed interface OccurrenceNotificationUnit {

    record Unmaterialized(Long seriesId, LocalDate occurrenceDate) implements OccurrenceNotificationUnit {}

    record Materialized(Long gameId) implements OccurrenceNotificationUnit {}
}
