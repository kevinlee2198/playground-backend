package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.RateLimitedException;

public class RateLimitException extends RateLimitedException {

    private final long retryAfterNanos;

    public RateLimitException(String message, long retryAfterNanos) {
        super(message);
        this.retryAfterNanos = retryAfterNanos;
    }

    public long getRetryAfterNanos() {
        return retryAfterNanos;
    }
}
