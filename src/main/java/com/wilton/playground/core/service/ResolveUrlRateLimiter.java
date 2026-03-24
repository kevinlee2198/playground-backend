package com.wilton.playground.core.service;

public interface ResolveUrlRateLimiter {
    void checkRateLimit(String userId);
}
