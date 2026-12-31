package com.wilton.playground.core.domain;

import java.time.Duration;
import java.time.Instant;

public enum GameReminderKind {
    QUESTION(Duration.ofDays(3)),
    DAY_BEFORE(Duration.ofDays(1));

    private final Duration lead;

    GameReminderKind(Duration lead) {
        this.lead = lead;
    }

    public Instant latestStartDueAt(Instant now) {
        return now.plus(lead);
    }

    public boolean isDueFor(Instant start, Instant now) {
        return !start.isAfter(latestStartDueAt(now));
    }
}
