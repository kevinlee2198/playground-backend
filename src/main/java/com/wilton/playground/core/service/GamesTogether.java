package com.wilton.playground.core.service;

import java.util.Collection;
import java.util.Set;

public interface GamesTogether {

    /**
     * Those of these persons who were in the same game as the account, by another row of it, and the game was played:
     * they cannot be that account. A game that is ahead and not played, or was cancelled without numbers, never counts.
     */
    Set<Long> findPersonsWhoPlayedWith(Collection<Long> personIds, Long userId);
}
