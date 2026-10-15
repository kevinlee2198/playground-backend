package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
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

    private final GameService gameService;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public GameIssueReportServiceImpl(
            GameService gameService, LeagueRateLimiter rateLimiter, ApplicationEventPublisher eventPublisher) {
        this.gameService = gameService;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public void reportGameIssue(ReportGameIssueRequest request, PlaygroundPrincipal principal) {
        // Read check first: a missing / unreadable game must not spend the reporter's budget.
        Game game = gameService.getGameStrict(request.gameId(), principal);
        rateLimiter.tryConsumeOrThrow("reportGameIssue:" + principal.id(), 1);
        eventPublisher.publishEvent(new GameIssueReportedEvent(
                game.getId(),
                game.getLeagueId(),
                game.getGroupId(),
                principal.id(),
                request.concernType(),
                request.note()));
        log.debug("Game-issue report accepted for game {} by user {}", game.getId(), principal.id());
    }
}
