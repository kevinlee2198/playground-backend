package com.wilton.playground.core.service;

import java.util.Collection;
import java.util.Set;

public interface GameResultPresence {

    /**
     * The ids among {@code gameIds} whose game has a reported result, confirmed or not. Read without a lock: a caller
     * that decides a write on the answer must already hold a lock on the games, which every result change waits for.
     */
    Set<Long> gameIdsWithResult(Collection<Long> gameIds);
}
