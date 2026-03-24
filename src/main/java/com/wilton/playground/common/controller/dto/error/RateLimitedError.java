package com.wilton.playground.common.controller.dto.error;

public record RateLimitedError(String message, int retryAfterSeconds) {}
