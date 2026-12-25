package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.core.service.ResolveUrlRateLimiter;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class ResolveUrlRateLimiterImpl implements ResolveUrlRateLimiter {
    private static final int PER_MINUTE_LIMIT = 20;
    private static final int PER_HOUR_LIMIT = 100;
    private static final Duration EVICTION_THRESHOLD = Duration.ofHours(1);

    private final TimeMeter timeMeter;
    private final ConcurrentHashMap<Long, BucketEntry> buckets = new ConcurrentHashMap<>();

    @Autowired
    ResolveUrlRateLimiterImpl() {
        this(TimeMeter.SYSTEM_MILLISECONDS);
    }

    ResolveUrlRateLimiterImpl(TimeMeter timeMeter) {
        this.timeMeter = timeMeter;
    }

    @Override
    public void checkRateLimit(Long userId) {
        evictStaleEntries();

        BucketEntry entry = buckets.computeIfAbsent(userId, this::createBucketEntry);
        entry.lastAccessedAt = Instant.now();

        if (!entry.bucket.tryConsume(1)) {
            throw new RateLimitedException("Too many URLs resolved in a short time");
        }
    }

    private BucketEntry createBucketEntry(Long userId) {
        Bucket bucket = Bucket.builder()
                .withCustomTimePrecision(timeMeter)
                .addLimit(Bandwidth.builder()
                        .capacity(PER_MINUTE_LIMIT)
                        .refillGreedy(PER_MINUTE_LIMIT, Duration.ofMinutes(1))
                        .build())
                .addLimit(Bandwidth.builder()
                        .capacity(PER_HOUR_LIMIT)
                        .refillGreedy(PER_HOUR_LIMIT, Duration.ofHours(1))
                        .build())
                .build();
        return new BucketEntry(bucket);
    }

    private void evictStaleEntries() {
        Instant threshold = Instant.now().minus(EVICTION_THRESHOLD);
        buckets.entrySet().removeIf(entry -> entry.getValue().lastAccessedAt.isBefore(threshold));
    }

    Map<Long, BucketEntry> getBuckets() {
        return buckets;
    }

    static class BucketEntry {
        final Bucket bucket;
        volatile Instant lastAccessedAt;

        BucketEntry(Bucket bucket) {
            this.bucket = bucket;
            this.lastAccessedAt = Instant.now();
        }
    }
}
