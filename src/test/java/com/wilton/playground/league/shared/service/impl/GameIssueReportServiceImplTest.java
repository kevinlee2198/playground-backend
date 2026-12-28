package com.wilton.playground.league.shared.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.shared.domain.GameIssueConcernType;
import com.wilton.playground.league.shared.event.GameIssueReportedEvent;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

class GameIssueReportServiceImplTest {

    private static final Long GAME_ID = 100L;
    private static final Long REPORTER_ID = 42L;

    @Mock
    private GameService gameService;

    @Mock
    private LeagueRateLimiter rateLimiter;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private GameIssueReportServiceImpl service;

    private final PlaygroundPrincipal principal = TestConstants.principal(REPORTER_ID);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameIssueReportServiceImpl(gameService, rateLimiter, eventPublisher);
    }

    @Nested
    class ReportGameIssue {

        @Test
        void leagueGame_publishesEventWithOwningLeague() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(7L, null));

            service.reportGameIssue(
                    new ReportGameIssueRequest(GAME_ID, GameIssueConcernType.INCORRECT_SCORE, "wrong score"),
                    principal);

            verify(eventPublisher)
                    .publishEvent(sameEventAs(new GameIssueReportedEvent(
                            GAME_ID, 7L, null, REPORTER_ID, GameIssueConcernType.INCORRECT_SCORE, "wrong score")));
        }

        @Test
        void groupGame_publishesEventWithOwningGroup() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(null, 9L));

            service.reportGameIssue(new ReportGameIssueRequest(GAME_ID, GameIssueConcernType.CONDUCT, null), principal);

            verify(eventPublisher)
                    .publishEvent(sameEventAs(new GameIssueReportedEvent(
                            GAME_ID, null, 9L, REPORTER_ID, GameIssueConcernType.CONDUCT, null)));
        }

        @Test
        void rateLimitKeyIsPerReporter() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(7L, null));

            service.reportGameIssue(new ReportGameIssueRequest(GAME_ID, GameIssueConcernType.OTHER, null), principal);

            verify(rateLimiter).tryConsumeOrThrow("reportGameIssue:" + REPORTER_ID, 1);
        }

        @Test
        void missingGame_throwsBeforeConsumingRateLimit() {
            when(gameService.getGameStrict(GAME_ID, principal))
                    .thenThrow(new ResourceNotFoundException("game", "id", GAME_ID));

            assertThatThrownBy(() -> service.reportGameIssue(
                            new ReportGameIssueRequest(GAME_ID, GameIssueConcernType.OTHER, null), principal))
                    .isInstanceOf(ResourceNotFoundException.class);
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void unreadableGame_throwsBeforeConsumingRateLimit() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenThrow(new AccessDeniedException("denied"));

            assertThatThrownBy(() -> service.reportGameIssue(
                            new ReportGameIssueRequest(GAME_ID, GameIssueConcernType.OTHER, null), principal))
                    .isInstanceOf(AccessDeniedException.class);
            verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void rateLimited_throwsAndDoesNotPublish() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(7L, null));
            doThrow(new RateLimitException("limit", 5_000_000_000L))
                    .when(rateLimiter)
                    .tryConsumeOrThrow(anyString(), anyInt());

            assertThatThrownBy(() -> service.reportGameIssue(
                            new ReportGameIssueRequest(GAME_ID, GameIssueConcernType.OTHER, null), principal))
                    .isInstanceOf(RateLimitException.class);
            verify(eventPublisher, never()).publishEvent(any());
        }
    }

    private static Game game(Long leagueId, Long groupId) {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setLeagueId(leagueId);
        game.setGroupId(groupId);
        return game;
    }
}
