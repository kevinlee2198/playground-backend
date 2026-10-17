package com.wilton.playground.league.competition.service;

import java.time.Instant;
import java.util.List;

/**
 * #13 {@code GAME_REMINDER} for league games (requirements §8, PR 12 spec §2.4): about two hours
 * before a SCHEDULED league game, both rosters are reminded. Principal-free — called by the
 * {@code PreGameReminderJob}.
 */
public interface LeagueGameReminderService {

    /** SCHEDULED league games starting in {@code (now, now + 2h]}. */
    List<Long> findDueGameIds(Instant now);

    /**
     * Re-checks the game (still SCHEDULED, still in the window), claims it and notifies both
     * rosters. Returns whether it sent; a claimed game is never reminded twice.
     */
    boolean remind(Long gameId, Instant now);
}
