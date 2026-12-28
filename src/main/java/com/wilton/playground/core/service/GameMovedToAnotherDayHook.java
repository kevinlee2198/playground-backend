package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.Game;

/**
 * Extension point that lets another module act on a planned game's move to another day without core depending on that
 * module.
 *
 * <p>Implementations run inside the move's transaction, with the game row lock held: what they write commits or rolls
 * back together with the new start.
 */
public interface GameMovedToAnotherDayHook {

    /** Called when the day at the game's place changed, not for another time on the same day. */
    void afterMoveToAnotherDay(Game game);
}
