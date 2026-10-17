package com.wilton.playground.league.casual.service;

import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit;
import java.time.Instant;
import java.util.List;

/**
 * Scheduled series-occurrence notifications: #12 {@code GAME_SERIES_OCCURRENCE_UPCOMING} and #13
 * {@code GAME_SERIES_OCCURRENCE_REMINDER} (requirements §8, PR 12 spec §2.4). Principal-free — called
 * by the Quartz jobs. Finding is a read-only pass; each unit is then sent in its own transaction,
 * which re-checks the unit and claims it before publishing, so a re-run never sends twice.
 */
public interface OccurrenceNotificationService {

    /** Occurrences starting in {@code (now + 2h, now + 24h]}. */
    List<OccurrenceNotificationUnit> findDueUpcoming(Instant now);

    /** Occurrences starting in {@code (now, now + 2h]}. */
    List<OccurrenceNotificationUnit> findDueReminders(Instant now);

    /**
     * Sends #12 when the unit is still due and unclaimed. Before materialization: active members
     * minus anyone who answered NO. After: YES responders plus the game's roster. Returns whether
     * it sent.
     */
    boolean sendUpcoming(OccurrenceNotificationUnit unit, Instant now);

    /**
     * Sends #13 when the unit is still due and unclaimed. Before materialization: YES and MAYBE
     * responders plus active members who haven't answered. After: YES responders plus the game's
     * roster. Never WAITLIST. Returns whether it sent.
     */
    boolean sendReminder(OccurrenceNotificationUnit unit, Instant now);
}
