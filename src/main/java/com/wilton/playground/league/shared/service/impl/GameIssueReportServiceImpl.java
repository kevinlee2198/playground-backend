package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameLeagueTeams;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.service.GameIssueReportService;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import com.wilton.playground.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameIssueReportServiceImpl implements GameIssueReportService {

    private static final Logger log = LoggerFactory.getLogger(GameIssueReportServiceImpl.class);
    private static final int MAX_NOTE_LENGTH = 1000;

    private final GameService gameService;
    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameSideService gameSideService;
    private final GameLeagueTeams gameLeagueTeams;
    private final NotificationService notificationService;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    GameIssueReportServiceImpl(
            GameService gameService,
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameSideService gameSideService,
            GameLeagueTeams gameLeagueTeams,
            NotificationService notificationService,
            LeagueRateLimiter rateLimiter,
            ApplicationEventPublisher eventPublisher) {
        this.gameService = gameService;
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameSideService = gameSideService;
        this.gameLeagueTeams = gameLeagueTeams;
        this.notificationService = notificationService;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public void reportGameIssue(ReportGameIssueRequest request, PlaygroundPrincipal principal) {
        if (request.note() != null && request.note().length() > MAX_NOTE_LENGTH) {
            throw new SizeException();
        }
        UUID eventId = eventIdOf(request, principal);
        if (notificationService.hasToldAnybodyOf(eventId)) {
            return;
        }
        boolean cannotPlay = request.concernType() == GameIssueConcernType.TEAM_CANNOT_PLAY;
        Game game = cannotPlay
                ? lockGameOfTheCaptain(request.gameId(), principal)
                : gameService.getGameStrict(request.gameId(), principal);
        rateLimiter.tryConsumeOrThrow("reportGameIssue:" + principal.id(), 1);
        eventPublisher.publishEvent(new GameIssueReportedEvent(
                eventId,
                game.getId(),
                game.getLeagueId(),
                game.getGroupId(),
                principal.id(),
                request.concernType(),
                cannotPlay ? captainedTeamIn(game.getId(), principal) : null,
                request.note()));
        log.debug("Game-issue report accepted for game {} by user {}", game.getId(), principal.id());
    }

    private Game lockGameOfTheCaptain(Long gameId, PlaygroundPrincipal principal) {
        LockedGame locked = gameWriteGate.lockForWrite(gameId).orElseThrow(GameNotFoundException::new);
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, GameAction.REPORT_CANNOT_PLAY)), locked, principal);
        return locked.game();
    }

    private Long captainedTeamIn(Long gameId, PlaygroundPrincipal principal) {
        Set<Long> captained = gameLeagueTeams.captainOfLeagueTeamIds(principal);
        return gameSideService.getSidesByGameIds(Set.of(gameId)).get(gameId).stream()
                .map(GameSide::getLeagueTeamId)
                .filter(captained::contains)
                .findFirst()
                .orElseThrow();
    }

    private static UUID eventIdOf(ReportGameIssueRequest request, PlaygroundPrincipal principal) {
        String sent = principal.id() + ":" + request.gameId() + ":" + request.concernType() + ":" + request.requestId();
        return UUID.nameUUIDFromBytes(sent.getBytes(StandardCharsets.UTF_8));
    }
}
