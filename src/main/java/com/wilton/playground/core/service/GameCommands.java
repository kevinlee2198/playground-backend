package com.wilton.playground.core.service;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Changes of games that another module decides on. A command asks no permission: the caller has asked. It runs only
 * inside the caller's transaction.
 */
public interface GameCommands {

    /**
     * Cancels, for an owner's archive, each game in {@code gameIds} that is SCHEDULED and starts after {@code
     * archivedAt}, decided from the locked rows: a game that changed after the caller read its id is skipped, never
     * failed. Locks the games in ascending id order. Tells open game pages of each cancel after commit, with no
     * application event, so this notifies nobody.
     *
     * <p>Precondition: the caller holds the owner row lock. Pass ids from a scalar query, so that no {@code Game} is
     * loaded before the locked load.
     *
     * @param archivedAt the archive's instant; only games starting strictly after it are cancelled
     * @return the cancelled ids, in ascending order
     */
    List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt);
}
