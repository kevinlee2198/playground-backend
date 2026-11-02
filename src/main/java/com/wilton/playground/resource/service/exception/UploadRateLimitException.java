package com.wilton.playground.resource.service.exception;

/** The caller has requested too many uploads in a short time. */
public class UploadRateLimitException extends RuntimeException {

    private final int retryAfterSeconds;

    public UploadRateLimitException(int retryAfterSeconds) {
        super("You are requesting uploads too quickly. Please try again shortly.");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
