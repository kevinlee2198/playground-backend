package com.wilton.playground.report.service.impl;

import com.wilton.playground.common.exception.RateLimitedException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
class ReportRateLimiter {

    private static final int PER_DAY_LIMIT = 20;

    private final Map<Long, Bucket> buckets = new ConcurrentHashMap<>();

    void consume(Long reporterId) {
        if (!buckets.computeIfAbsent(reporterId, _ -> newBucket()).tryConsume(1)) {
            throw new RateLimitedException("Too many reports");
        }
    }

    private static Bucket newBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(PER_DAY_LIMIT)
                        .refillGreedy(PER_DAY_LIMIT, Duration.ofDays(1))
                        .build())
                .build();
    }
}
