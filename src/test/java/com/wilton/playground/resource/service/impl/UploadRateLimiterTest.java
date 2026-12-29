package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class UploadRateLimiterTest {

    private static final DataSize VIDEO_PER_DAY = DataSize.ofGigabytes(100);
    private static final long GIB = DataSize.ofGigabytes(1).toBytes();

    private static void consume(UploadRateLimiter limiter, Long userId, int times) {
        for (int i = 0; i < times; i++) {
            limiter.consume(userId);
        }
    }

    @Test
    void underTheMinuteLimit_passes() {
        UploadRateLimiter limiter = new UploadRateLimiter(3, 100, VIDEO_PER_DAY);

        assertThatCode(() -> consume(limiter, 1L, 3)).doesNotThrowAnyException();
    }

    @Test
    void overTheMinuteLimit_isRateLimited() {
        UploadRateLimiter limiter = new UploadRateLimiter(3, 100, VIDEO_PER_DAY);
        consume(limiter, 1L, 3);

        assertThatThrownBy(() -> limiter.consume(1L)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void overTheHourLimit_isRateLimited() {
        UploadRateLimiter limiter = new UploadRateLimiter(100, 3, VIDEO_PER_DAY);
        consume(limiter, 1L, 3);

        assertThatThrownBy(() -> limiter.consume(1L)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void usersHaveIndependentBuckets() {
        UploadRateLimiter limiter = new UploadRateLimiter(1, 100, VIDEO_PER_DAY);
        limiter.consume(1L);

        assertThatCode(() -> limiter.consume(2L)).doesNotThrowAnyException();
    }

    @Test
    void defaultLimits_areThirtyPerMinute() {
        PlaygroundConfigurationProperties properties = new PlaygroundConfigurationProperties();
        properties.getStorage().getVideoUpload().setMaxSizePerDay(VIDEO_PER_DAY);
        UploadRateLimiter limiter = new UploadRateLimiter(properties);

        assertThatCode(() -> consume(limiter, 1L, 30)).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.consume(1L)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void videos_countAgainstTheRequests_too() {
        UploadRateLimiter limiter = new UploadRateLimiter(1, 100, VIDEO_PER_DAY);
        limiter.consumeVideo(1L, 1);

        assertThatThrownBy(() -> limiter.consumeVideo(1L, 1)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void videosOfADay_areLimitedByTheirSizeTogether_forEachPerson() {
        UploadRateLimiter limiter = new UploadRateLimiter(100, 100, VIDEO_PER_DAY);
        limiter.consumeVideo(1L, 60 * GIB);

        assertThatThrownBy(() -> limiter.consumeVideo(1L, 50 * GIB)).isInstanceOf(RateLimitedException.class);
        assertThatCode(() -> limiter.consumeVideo(1L, 40 * GIB)).doesNotThrowAnyException();
        assertThatCode(() -> limiter.consumeVideo(2L, 100 * GIB)).doesNotThrowAnyException();
    }
}
