package com.wilton.playground.league.exception;

public class RateLimitException extends RuntimeException {

    private final long retryAfterNanos;

    public RateLimitException(String message, long retryAfterNanos) {
        super(message);
        this.retryAfterNanos = retryAfterNanos;
    }

    public long getRetryAfterNanos() {
        return retryAfterNanos;
    }
}
