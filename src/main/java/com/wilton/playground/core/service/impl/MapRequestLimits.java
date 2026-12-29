package com.wilton.playground.core.service.impl;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class MapRequestLimits {

    private static final int PER_PERSON_A_MINUTE = 60;
    private static final int PER_PERSON_A_DAY = 300;
    private static final int ALL_VISITORS_A_MINUTE = 60;
    private static final int ALL_VISITORS_A_DAY = 1000;
    private static final int FOR_EVERYBODY_A_SECOND = 5;

    private final TimeMeter timeMeter;
    private final Map<Long, Bucket> bucketsByUserId = new ConcurrentHashMap<>();
    private final Bucket visitors;
    private final Bucket everybody;

    @Autowired
    MapRequestLimits() {
        this(TimeMeter.SYSTEM_MILLISECONDS);
    }

    MapRequestLimits(TimeMeter timeMeter) {
        this.timeMeter = timeMeter;
        this.visitors = bucketFor(ALL_VISITORS_A_MINUTE, ALL_VISITORS_A_DAY);
        this.everybody = bucket(limit(FOR_EVERYBODY_A_SECOND, Duration.ofSeconds(1)));
    }

    boolean allow(Long userId) {
        Bucket asking = userId == null
                ? visitors
                : bucketsByUserId.computeIfAbsent(userId, _ -> bucketFor(PER_PERSON_A_MINUTE, PER_PERSON_A_DAY));
        return asking.tryConsume(1) && everybody.tryConsume(1);
    }

    private Bucket bucketFor(int requestsAMinute, int requestsADay) {
        return bucket(limit(requestsAMinute, Duration.ofMinutes(1)), limit(requestsADay, Duration.ofDays(1)));
    }

    private Bucket bucket(Bandwidth... limits) {
        var builder = Bucket.builder().withCustomTimePrecision(timeMeter);
        for (Bandwidth limit : limits) {
            builder.addLimit(limit);
        }
        return builder.build();
    }

    private static Bandwidth limit(int requests, Duration period) {
        return Bandwidth.builder()
                .capacity(requests)
                .refillGreedy(requests, period)
                .build();
    }
}
