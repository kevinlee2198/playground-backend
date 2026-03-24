package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.service.ResolveUrlRateLimiter;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ResolveUrlRateLimiterImpl implements ResolveUrlRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(ResolveUrlRateLimiterImpl.class);

    private static final int PER_MINUTE_LIMIT = 20;
    private static final int PER_HOUR_LIMIT = 100;
    private static final Duration EVICTION_THRESHOLD = Duration.ofHours(1);

    private final ConcurrentHashMap<String, BucketEntry> buckets = new ConcurrentHashMap<>();

    @Override
    public void checkRateLimit(String userId) {
        evictStaleEntries();

        BucketEntry entry = buckets.computeIfAbsent(userId, this::createBucketEntry);
        entry.lastAccessedAt = Instant.now();

        if (!entry.bucket.tryConsume(1)) {
            log.warn("User {} exceeded URL resolution rate limit", userId);
            throw new RateLimitExceededException("You are resolving URLs too frequently. Please slow down.", 60);
        }
    }

    private BucketEntry createBucketEntry(String userId) {
        Bucket bucket = Bucket.builder()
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

    // Package-private for testing
    Map<String, BucketEntry> getBuckets() {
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
