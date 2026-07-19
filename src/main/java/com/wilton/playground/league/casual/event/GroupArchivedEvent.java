package com.wilton.playground.league.casual.event;

import java.util.List;

/**
 * Emitted when a group is archived. {@code cascadedSeriesIds} lists the {@code GameSeries} rows
 * that were transitioned {@code ACTIVE → ENDED} in the same transaction (requirements §3.9 archive
 * cascade); empty when the group had no active series.
 */
public record GroupArchivedEvent(Long groupId, List<Long> cascadedSeriesIds) {}
