package com.wilton.playground.user.service;

import com.wilton.playground.user.exception.IcalTokenRateLimitException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Bucket4j-backed limiter for {@code rotateIcalToken}: 5 rotations per user per hour, refilled
 * greedily. Buckets are keyed {@code rotateIcalToken:{userId}}, created lazily and held in memory
 * only (they do not survive restarts).
 */
@Component
public class IcalTokenRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(IcalTokenRateLimiter.class);

    private static final int CAPACITY = 5;
    private static final Duration REFILL_PERIOD = Duration.ofHours(1);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    /**
     * @throws IcalTokenRateLimitException if the user has used up their rotations; carries the
     *     nanos until the next one is available.
     */
    public void tryConsumeOrThrow(Long userId) {
        String bucketKey = "rotateIcalToken:" + userId;
        Bucket bucket = buckets.computeIfAbsent(bucketKey, key -> newBucket());
        if (bucket.tryConsume(1)) {
            return;
        }
        long retryAfterNanos = bucket.estimateAbilityToConsume(1).getNanosToWaitForRefill();
        log.warn("Rate limit exhausted for key '{}' (retry after {}ns)", bucketKey, retryAfterNanos);
        throw new IcalTokenRateLimitException(retryAfterNanos);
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
