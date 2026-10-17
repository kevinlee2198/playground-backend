package com.wilton.playground.league.shared.service;

import java.time.Duration;
import java.time.Instant;

/**
 * Lead times of the scheduled game notifications (requirements §8 #12 / #13). Windows are rolling —
 * {@code (now, now + lead]} — so a missed run catches up on the next tick. #12 stops where #13 starts,
 * so a short-notice occurrence gets only the reminder.
 */
public final class ReminderWindows {

    /** #13: sent once an occurrence or game starts within this lead. */
    public static final Duration REMINDER_LEAD = Duration.ofHours(2);

    /** #12: sent once an occurrence starts within this lead, unless it is already inside {@link #REMINDER_LEAD}. */
    public static final Duration UPCOMING_LEAD = Duration.ofHours(24);

    private ReminderWindows() {}

    /** {@code start ∈ (now, now + REMINDER_LEAD]}. */
    public static boolean inReminderWindow(Instant start, Instant now) {
        return start.isAfter(now) && !start.isAfter(now.plus(REMINDER_LEAD));
    }

    /** {@code start ∈ (now + REMINDER_LEAD, now + UPCOMING_LEAD]}. */
    public static boolean inUpcomingWindow(Instant start, Instant now) {
        return start.isAfter(now.plus(REMINDER_LEAD)) && !start.isAfter(now.plus(UPCOMING_LEAD));
    }
}
