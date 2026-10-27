package com.wilton.playground.user.exception;

/**
 * Thrown when a user rotates their iCal token too often. {@code retryAfterNanos} is the wait
 * reported by Bucket4j's {@code estimateAbilityToConsume}.
 */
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
