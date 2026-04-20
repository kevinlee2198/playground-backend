package com.wilton.playground.league.shared.controller.dto.error;

public record RateLimitError(String message, int retryAfterSeconds) {}
