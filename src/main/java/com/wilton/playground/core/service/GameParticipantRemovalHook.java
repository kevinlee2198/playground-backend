package com.wilton.playground.core.service;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

/**
 * Called synchronously inside the transaction that takes accounts off a recorded game, after the game row is
 * locked. Implementations delete what those accounts recorded on that game; they must not load or lock the game.
 */
public interface GameParticipantRemovalHook {

    void onAccountsRemoved(Long gameId, SportType sportType, Set<Long> userIds);
}
