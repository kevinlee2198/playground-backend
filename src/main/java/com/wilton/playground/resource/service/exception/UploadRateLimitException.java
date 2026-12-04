package com.wilton.playground.resource.service.exception;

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
