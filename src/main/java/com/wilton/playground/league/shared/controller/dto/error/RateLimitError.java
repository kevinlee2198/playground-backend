package com.wilton.playground.league.shared.controller.dto.error;

import com.wilton.playground.league.exception.RateLimitException;

public record RateLimitError(String message, int retryAfterSeconds) {

    /**
     * Builds a {@code RateLimitError} from a thrown {@link RateLimitException}, converting the
     * nanosecond retry hint reported by Bucket4j to whole seconds (floored at 1 so clients never
     * see a {@code retryAfterSeconds} of 0).
     */
    public static RateLimitError from(RateLimitException e) {
        long seconds = Math.max(1L, (long) Math.ceil(e.getRetryAfterNanos() / 1_000_000_000.0));
        return new RateLimitError(e.getMessage(), (int) seconds);
    }
}
