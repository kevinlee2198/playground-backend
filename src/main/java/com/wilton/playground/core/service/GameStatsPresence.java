package com.wilton.playground.core.service;

import java.util.Collection;
import java.util.Set;

public interface GameStatsPresence {

    /**
     * The games in which anybody with a place has a number, also somebody who does not play any more. A row whose
     * numbers were all cleared does not count. Read without a lock: a caller that decides a write on the answer must
     * already hold a lock on the games, which every save of statistics waits for.
     */
    Set<Long> findGamesWithNumbersAmong(Collection<Long> gameIds);
}
