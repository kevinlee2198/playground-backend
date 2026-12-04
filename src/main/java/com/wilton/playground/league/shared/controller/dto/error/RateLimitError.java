package com.wilton.playground.league.shared.controller.dto.error;

import com.wilton.playground.league.exception.RateLimitException;

public record RateLimitError(String message, int retryAfterSeconds) {

    public static RateLimitError from(RateLimitException e) {
        long seconds = Math.max(1L, (long) Math.ceil(e.getRetryAfterNanos() / 1_000_000_000.0));
        return new RateLimitError(e.getMessage(), (int) seconds);
    }
}
