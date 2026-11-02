package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.service.exception.UploadRateLimitException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Bucket4j-backed limiter for {@code requestUpload}: per user, bursts of 30 then 30 per minute, and bursts
 * of 200 then 200 per hour, refilled greedily.
 * Buckets are created lazily and held in memory only. Deliberately a third copy of the per-user limiter shape
 * ({@code ResolveUrlRateLimiterImpl}, {@code IcalTokenRateLimiter}), because {@code resource} may not depend on
 * {@code core}.
 */
@Component
public class UploadRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(UploadRateLimiter.class);

    private static final int PER_MINUTE_LIMIT = 30;
    private static final int PER_HOUR_LIMIT = 200;

    private final int perMinute;
    private final int perHour;
    private final Map<Long, Bucket> buckets = new ConcurrentHashMap<>();

    @Autowired
    public UploadRateLimiter() {
        this(PER_MINUTE_LIMIT, PER_HOUR_LIMIT);
    }

    UploadRateLimiter(int perMinute, int perHour) {
        this.perMinute = perMinute;
        this.perHour = perHour;
    }

    /**
     * @throws UploadRateLimitException if the user is over either band; carries the seconds until a token is
     *     available.
     */
    public void consume(Long userId) {
        Bucket bucket = buckets.computeIfAbsent(userId, _ -> newBucket());
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return;
        }
        int retryAfterSeconds = (int) Math.max(1, Math.ceil(probe.getNanosToWaitForRefill() / 1_000_000_000.0));
        log.warn("rate_limited userId={} operation=requestUpload", userId);
        throw new UploadRateLimitException(retryAfterSeconds);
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
