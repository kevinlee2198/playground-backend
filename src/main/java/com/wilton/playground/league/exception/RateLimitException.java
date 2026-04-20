package com.wilton.playground.league.exception;

/**
 * Thrown when a Bucket4j rate-limit bucket is exhausted. The {@code retryAfterNanos} field
 * carries the nanosecond duration reported by {@code estimateAbilityToConsume}. Error mappers
 * convert this to {@code retryAfterSeconds} using {@code Math.ceil(nanos / 1_000_000_000.0)}
 * when surfacing a {@code RateLimitError} GraphQL DTO.
 */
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
