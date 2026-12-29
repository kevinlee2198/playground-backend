package com.wilton.playground.league.shared.service;

import java.time.Duration;
import java.time.Instant;

public final class ReminderWindows {

    public static final Duration REMINDER_LEAD = Duration.ofHours(2);

    private ReminderWindows() {}

    public static boolean inReminderWindow(Instant start, Instant now) {
        return start.isAfter(now) && !start.isAfter(now.plus(REMINDER_LEAD));
    }
}
