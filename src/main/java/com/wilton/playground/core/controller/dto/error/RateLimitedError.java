package com.wilton.playground.core.controller.dto.error;

public record RateLimitedError(String message, int retryAfterSeconds) {}
