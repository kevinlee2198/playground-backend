package com.wilton.playground.core.service.dto.event;

import java.util.Set;
import java.util.UUID;

/**
 * One act on a group or its series moved or cancelled SCHEDULED games of the group. The games have no event of their
 * own, so that each person hears of the act once.
 *
 * @param gameIdsWithAnotherStart those of {@code gameIds} whose clock time at the place changed
 */
public record GamesChangedEvent(
        UUID eventId, Long groupId, Long actorId, Set<Long> gameIds, Set<Long> gameIdsWithAnotherStart) {

    public GamesChangedEvent(Long groupId, Long actorId, Set<Long> gameIds, Set<Long> gameIdsWithAnotherStart) {
        this(UUID.randomUUID(), groupId, actorId, gameIds, gameIdsWithAnotherStart);
    }
}
