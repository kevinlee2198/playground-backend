package com.wilton.playground.core.service;

public interface LinkSubmissionRateLimiter {
    void checkRateLimit(String userId, Long gameId);
}
