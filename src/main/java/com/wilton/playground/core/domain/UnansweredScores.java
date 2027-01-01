package com.wilton.playground.core.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * A score that one team of a league game sent counts by itself once the other team has left it unanswered for seven
 * days. A query uses {@link #SQL} on a game named {@code g} and its result {@code r}, binds {@code :sentUntil} from
 * {@link #sentUntil}, and leaves out archived leagues itself.
 */
public final class UnansweredScores {

    public static final String SQL = "r.reported_at <= :sentUntil and r.objected_at is null and r.confirmed_at is null"
            + " and g.origin <> 'LOGGED'";

    private static final Duration TIME_TO_ANSWER = Duration.ofDays(7);

    private UnansweredScores() {}

    public static Instant sentUntil(Instant now) {
        return now.minus(TIME_TO_ANSWER);
    }

    /** Null when the score counts only once somebody confirms it, and when none waits. */
    public static Instant countsAt(Game game, GameResult result, boolean isArchived) {
        boolean countsByItself =
                result.isWaiting() && !result.wasObjectedTo() && game.getOrigin() != GameOrigin.LOGGED && !isArchived;
        return countsByItself ? result.getReportedAt().plus(TIME_TO_ANSWER) : null;
    }
}
