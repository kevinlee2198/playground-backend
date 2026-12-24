package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.reference.RequestReference;

public record RateLimitedError(String message, int retryAfterSeconds, String reference) {

    public RateLimitedError(String message, int retryAfterSeconds) {
        this(message, retryAfterSeconds, RequestReference.current());
    }
}
