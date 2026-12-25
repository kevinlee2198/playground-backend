package com.wilton.playground.user.service;

import com.wilton.playground.common.exception.RateLimitedException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class IcalTokenRateLimiter {

    private static final int CAPACITY = 5;
    private static final Duration REFILL_PERIOD = Duration.ofHours(1);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public void tryConsumeOrThrow(Long userId) {
        String bucketKey = "rotateIcalToken:" + userId;
        Bucket bucket = buckets.computeIfAbsent(bucketKey, key -> newBucket());
        if (!bucket.tryConsume(1)) {
            throw new RateLimitedException("Too many calendar token rotations");
        }
    }

    private static Bucket newBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(CAPACITY)
                        .refillGreedy(CAPACITY, REFILL_PERIOD)
                        .build())
                .build();
    }
}
