package com.wilton.playground.core.service;

/**
 * Extension point that lets another module react to a game's results being unfinalized without core
 * depending on that module.
 *
 * <p>Implementations run synchronously, inside the unfinalize transaction, after the game row lock is
 * held and before the status transition. A thrown exception rolls the unfinalize back. A typed hook is
 * used instead of an event listener so a failure in the hook (for example a missing audit row) aborts the
 * unfinalize rather than being swallowed.
 */
public interface GameFinalizationHook {

    /**
     * Called before a FINALIZED game moves back to COMPLETE.
     *
     * @param gameId the game being unfinalized, already locked by the caller
     * @param actorId the user performing the unfinalize or void
     */
    void beforeUnfinalize(Long gameId, Long actorId);
}
