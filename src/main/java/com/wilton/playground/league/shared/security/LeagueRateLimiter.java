package com.wilton.playground.league.shared.security;

import com.wilton.playground.league.exception.RateLimitException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.EstimationProbe;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LeagueRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(LeagueRateLimiter.class);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public void tryConsumeOrThrow(String bucketKey, int tokens) {
        BucketKind kind = resolveKind(bucketKey);
        Bucket bucket =
                buckets.computeIfAbsent(bucketKey, key -> kind.bucketFactory().get());

        if (bucket.tryConsume(tokens)) {
            return;
        }

        EstimationProbe probe = bucket.estimateAbilityToConsume(tokens);
        long retryAfterNanos = probe.getNanosToWaitForRefill();
        log.warn("Rate limit exhausted for key '{}' (retry after {}ns)", bucketKey, retryAfterNanos);
        throw new RateLimitException("Rate limit exceeded for " + kind.key(), retryAfterNanos);
    }

    private static BucketKind resolveKind(String bucketKey) {
        int colon = bucketKey.indexOf(':');
        String prefix = colon < 0 ? bucketKey : bucketKey.substring(0, colon);
        BucketKind kind = BucketKind.forKey(prefix);
        if (kind == null) {
            throw new IllegalArgumentException("Unknown rate-limit bucket prefix: " + prefix);
        }
        return kind;
    }

    enum BucketKind {
        SEND_INVITATIONS(
                "sendInvitations",
                () -> Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(10)
                                .refillGreedy(10, Duration.ofHours(1))
                                .build())
                        .build()),
        RESEND_INVITATION(
                "resendInvitation",
                () -> Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(3)
                                .refillGreedy(3, Duration.ofHours(1))
                                .build())
                        .build()),
        CREATE_INVITE_LINK(
                "createInviteLink",
                () -> Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(10)
                                .refillGreedy(10, Duration.ofHours(1))
                                .build())
                        .build()),
        REPORT_GAME_ISSUE(
                "reportGameIssue",
                () -> Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(3)
                                .refillGreedy(3, Duration.ofHours(24))
                                .build())
                        .build()),
        DISPUTE_GAME_RESULT(
                "disputeGameResult",
                () -> Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(1)
                                .refillGreedy(1, Duration.ofHours(24))
                                .build())
                        .build());

        private final String key;
        private final Supplier<Bucket> bucketFactory;

        BucketKind(String key, Supplier<Bucket> bucketFactory) {
            this.key = key;
            this.bucketFactory = bucketFactory;
        }

        String key() {
            return key;
        }

        Supplier<Bucket> bucketFactory() {
            return bucketFactory;
        }

        static BucketKind forKey(String key) {
            for (BucketKind kind : values()) {
                if (kind.key.equals(key)) {
                    return kind;
                }
            }
            return null;
        }
    }
}
