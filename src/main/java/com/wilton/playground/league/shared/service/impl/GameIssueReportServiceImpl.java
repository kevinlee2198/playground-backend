package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.service.GameIssueReportService;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameIssueReportServiceImpl implements GameIssueReportService {

    private static final Logger log = LoggerFactory.getLogger(GameIssueReportServiceImpl.class);

    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public GameIssueReportServiceImpl(LeagueRateLimiter rateLimiter, ApplicationEventPublisher eventPublisher) {
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public void reportGameIssue(ReportGameIssueRequest request, Long reporterId) {
        rateLimiter.tryConsumeOrThrow("reportGameIssue:" + request.gameId() + ":" + reporterId, 1);
        // TODO(PR 11): notification fan-out to owning-aggregate admins + game scorekeeper.
        eventPublisher.publishEvent(
                new GameIssueReportedEvent(request.gameId(), reporterId, request.concernType(), request.note()));
        log.debug("Game-issue report accepted for game {} by user {}", request.gameId(), reporterId);
    }
}
