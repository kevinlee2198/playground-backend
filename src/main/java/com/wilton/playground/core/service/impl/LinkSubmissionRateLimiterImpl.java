package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.LinkSubmissionRateLimiter;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class LinkSubmissionRateLimiterImpl implements LinkSubmissionRateLimiter {
    private static final int MAX_LINKS_PER_GAME_PER_USER_PER_HOUR = 10;
    private static final int MAX_LINKS_PER_USER_PER_DAY = 30;

    private final GameMediaRepository gameMediaRepository;

    @Autowired
    LinkSubmissionRateLimiterImpl(GameMediaRepository gameMediaRepository) {
        this.gameMediaRepository = gameMediaRepository;
    }

    @Override
    public void checkRateLimit(Long userId, Long gameId) {
        Instant oneHourAgo = Instant.now().minus(Duration.ofHours(1));
        long countPerGamePerUserHourly = gameMediaRepository.countLinksPerGamePerUserSince(userId, gameId, oneHourAgo);

        if (countPerGamePerUserHourly >= MAX_LINKS_PER_GAME_PER_USER_PER_HOUR) {
            throw new RateLimitedException("Too many links added to one game in an hour");
        }

        Instant oneDayAgo = Instant.now().minus(Duration.ofHours(24));
        long countPerUserDaily = gameMediaRepository.countLinksPerUserSince(userId, oneDayAgo);

        if (countPerUserDaily >= MAX_LINKS_PER_USER_PER_DAY) {
            throw new RateLimitedException("Too many links added in a day");
        }
    }
}
