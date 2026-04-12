package com.wilton.playground.core.service;

public interface LinkSubmissionRateLimiter {
    void checkRateLimit(Long userId, Long gameId);
}
