package com.wilton.playground.core.service;

import java.time.Instant;
import java.util.List;

public interface GameReminders {

    List<Long> findDueGameIds(Instant now);

    /** Returns whether anything of this game went out now. */
    boolean askAndRemind(Long gameId, Instant now);
}
