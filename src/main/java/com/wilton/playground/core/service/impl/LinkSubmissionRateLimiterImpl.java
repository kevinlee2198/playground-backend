package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.LinkSubmissionRateLimiter;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class LinkSubmissionRateLimiterImpl implements LinkSubmissionRateLimiter {
    private static final Logger log = LoggerFactory.getLogger(LinkSubmissionRateLimiterImpl.class);

    private static final int MAX_LINKS_PER_GAME_PER_USER_PER_HOUR = 10;
    private static final int MAX_LINKS_PER_USER_PER_DAY = 30;

    private final GameMediaRepository gameMediaRepository;

    @Autowired
    public LinkSubmissionRateLimiterImpl(GameMediaRepository gameMediaRepository) {
        this.gameMediaRepository = gameMediaRepository;
    }

    @Override
    public void checkRateLimit(String userId, Long gameId) {
        Instant oneHourAgo = Instant.now().minus(Duration.ofHours(1));
        long countPerGamePerUserHourly = gameMediaRepository.countLinksPerGamePerUserSince(userId, gameId, oneHourAgo);

        if (countPerGamePerUserHourly >= MAX_LINKS_PER_GAME_PER_USER_PER_HOUR) {
            log.warn("User {} exceeded per-game hourly link submission rate limit for game {}", userId, gameId);
            throw new RateLimitExceededException(
                    "You have submitted too many links to this game. Please try again later.", 3600);
        }

        Instant oneDayAgo = Instant.now().minus(Duration.ofHours(24));
        long countPerUserDaily = gameMediaRepository.countLinksPerUserSince(userId, oneDayAgo);

        if (countPerUserDaily >= MAX_LINKS_PER_USER_PER_DAY) {
            log.warn("User {} exceeded daily link submission rate limit", userId);
            throw new RateLimitExceededException(
                    "You have submitted too many links today. Please try again tomorrow.", 86400);
        }
    }
}
