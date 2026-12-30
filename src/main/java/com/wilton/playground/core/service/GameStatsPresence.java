package com.wilton.playground.core.service;

public interface GameStatsPresence {

    /**
     * Whether anybody with a place in the game has a number, also somebody who does not play any more. A row whose
     * numbers were all cleared does not count. Read without a lock: a caller that decides a write on the answer must
     * already hold a lock on the game, which every save of statistics waits for.
     */
    boolean hasNumbers(Long gameId);
}
