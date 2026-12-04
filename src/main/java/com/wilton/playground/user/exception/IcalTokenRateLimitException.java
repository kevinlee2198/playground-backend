package com.wilton.playground.user.exception;

public class IcalTokenRateLimitException extends RuntimeException {

    private final long retryAfterNanos;

    public IcalTokenRateLimitException(long retryAfterNanos) {
        super("Too many calendar token rotations");
        this.retryAfterNanos = retryAfterNanos;
    }

    public long getRetryAfterNanos() {
        return retryAfterNanos;
    }
}
