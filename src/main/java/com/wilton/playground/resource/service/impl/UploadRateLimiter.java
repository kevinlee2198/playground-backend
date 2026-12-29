package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
class UploadRateLimiter {

    private static final int PER_MINUTE_LIMIT = 30;
    private static final int PER_HOUR_LIMIT = 200;

    private final int perMinute;
    private final int perHour;
    private final DataSize videoPerDay;
    private final Map<Long, Bucket> buckets = new ConcurrentHashMap<>();
    private final Map<Long, Bucket> videoBytes = new ConcurrentHashMap<>();

    @Autowired
    UploadRateLimiter(PlaygroundConfigurationProperties configProperties) {
        this(
                PER_MINUTE_LIMIT,
                PER_HOUR_LIMIT,
                configProperties.getStorage().getVideoUpload().getMaxSizePerDay());
    }

    UploadRateLimiter(int perMinute, int perHour, DataSize videoPerDay) {
        this.perMinute = perMinute;
        this.perHour = perHour;
        this.videoPerDay = videoPerDay;
    }

    public void consume(Long userId) {
        Bucket bucket = buckets.computeIfAbsent(userId, _ -> newBucket());
        if (!bucket.tryConsume(1)) {
            throw new RateLimitedException("Too many uploads requested");
        }
    }

    public void consumeVideo(Long userId, long bytes) {
        consume(userId);
        Bucket bucket = videoBytes.computeIfAbsent(userId, _ -> newVideoBucket());
        if (!bucket.tryConsume(bytes)) {
            throw new RateLimitedException("Too much video in a day");
        }
    }

    private Bucket newVideoBucket() {
        return Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(videoPerDay.toBytes())
                        .refillGreedy(videoPerDay.toBytes(), Duration.ofDays(1))
                        .build())
                .build();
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
