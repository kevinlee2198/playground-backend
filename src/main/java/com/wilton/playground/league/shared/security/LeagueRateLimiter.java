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

/**
 * Bucket4j-backed rate limiter for league-module mutations. Each bucket key maps to an
 * independent {@link Bucket} with the bandwidth configuration declared in {@link BucketKind}.
 * Keys are composed by the caller per design §13, e.g. {@code sendInvitations:{userId}:{ownerId}}.
 *
 * <p>Thread-safe: buckets are created lazily via {@link ConcurrentHashMap#computeIfAbsent}.
 * In-memory only; instances do not survive restarts.
 */
@Component
public class LeagueRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(LeagueRateLimiter.class);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    /**
     * Attempts to consume {@code tokens} from the bucket identified by {@code bucketKey}. The
     * bucket's bandwidth is derived from the prefix of {@code bucketKey} (the portion before the
     * first {@code ':'}), which must match a {@link BucketKind#key()}.
     *
     * @throws RateLimitException if the bucket cannot satisfy the request; the exception carries
     *     the nanos reported by {@link Bucket#estimateAbilityToConsume(long)}.
     * @throws IllegalArgumentException if {@code bucketKey} does not start with a known kind.
     */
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

    /**
     * Centralised per-key bucket configuration. Values come from design §13.
     */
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
