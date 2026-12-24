package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.RateLimitedException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class UploadRateLimiter {

    private static final int PER_MINUTE_LIMIT = 30;
    private static final int PER_HOUR_LIMIT = 200;

    private final int perMinute;
    private final int perHour;
    private final Map<Long, Bucket> buckets = new ConcurrentHashMap<>();

    @Autowired
    UploadRateLimiter() {
        this(PER_MINUTE_LIMIT, PER_HOUR_LIMIT);
    }

    UploadRateLimiter(int perMinute, int perHour) {
        this.perMinute = perMinute;
        this.perHour = perHour;
    }

    public void consume(Long userId) {
        Bucket bucket = buckets.computeIfAbsent(userId, _ -> newBucket());
        if (!bucket.tryConsume(1)) {
            throw new RateLimitedException("Too many uploads requested");
        }
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(perMinute)
                        .refillGreedy(perMinute, Duration.ofMinutes(1))
                        .build())
                .addLimit(Bandwidth.builder()
                        .capacity(perHour)
                        .refillGreedy(perHour, Duration.ofHours(1))
                        .build())
                .build();
    }
}
