package com.wilton.playground.league.shared.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.LeagueOfGame;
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
import com.wilton.playground.league.shared.service.dto.ReportGameIssueRequest;
import com.wilton.playground.notification.service.NotificationService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class GameIssueReportServiceImplTest {

    private static final Long GAME_ID = 100L;
    private static final Long REPORTER_ID = 42L;
    private static final UUID REQUEST_ID = UUID.randomUUID();

    @Mock
    private GameService gameService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameActions gameActions;

    @Mock
    private GameSideService gameSideService;

    @Mock
    private GameLeagueTeams gameLeagueTeams;

    @Mock
    private NotificationService notificationService;

    @Mock
    private LeagueRateLimiter rateLimiter;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private GameIssueReportServiceImpl service;

    private final PlaygroundPrincipal principal = TestConstants.principal(REPORTER_ID);

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameIssueReportServiceImpl(
                gameService,
                gameWriteGate,
                gameActions,
                gameSideService,
                gameLeagueTeams,
                notificationService,
                rateLimiter,
                eventPublisher);
    }

    @Nested
    class ReportGameIssue {

        @Test
        void leagueGame_publishesEventWithOwningLeague() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(7L, null));

            report(GameIssueConcernType.INCORRECT_SCORE, "wrong score");

            verify(eventPublisher)
                    .publishEvent(
                            sameEventAs(event(7L, null, GameIssueConcernType.INCORRECT_SCORE, null, "wrong score")));
        }

        @Test
        void groupGame_publishesEventWithOwningGroup() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(null, 9L));

            report(GameIssueConcernType.CONDUCT, null);

            verify(eventPublisher).publishEvent(sameEventAs(event(null, 9L, GameIssueConcernType.CONDUCT, null, null)));
        }

        @Test
        void rateLimitKeyIsPerReporter() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(7L, null));

            report(GameIssueConcernType.OTHER, null);

            verify(rateLimiter).tryConsumeOrThrow("reportGameIssue:" + REPORTER_ID, 1);
        }

        @Test
        void hiddenOrMissingGame_throwsBeforeConsumingRateLimit() {
            when(gameService.getGameStrict(GAME_ID, principal))
                    .thenThrow(new ResourceNotFoundException("game", "id", GAME_ID));

            assertThatThrownBy(() -> report(GameIssueConcernType.OTHER, null))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertNothingHappened();
        }

        @Test
        void rateLimited_throwsAndDoesNotPublish() {
            when(gameService.getGameStrict(GAME_ID, principal)).thenReturn(game(7L, null));
            doThrow(new RateLimitedException("limit")).when(rateLimiter).tryConsumeOrThrow(anyString(), anyInt());

            assertThatThrownBy(() -> report(GameIssueConcernType.OTHER, null)).isInstanceOf(RateLimitedException.class);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void theSameRequestAgain_isTheSameEvent_andThatOfAnotherPersonOrOfAnotherKindIsNot() {
            when(gameService.getGameStrict(any(), any())).thenReturn(game(7L, null));
            ReportGameIssueRequest request =
                    new ReportGameIssueRequest(REQUEST_ID, GAME_ID, GameIssueConcernType.OTHER, null);

            service.reportGameIssue(request, principal);
            service.reportGameIssue(request, principal);
            service.reportGameIssue(request, TestConstants.principal(43L));
            report(GameIssueConcernType.CONDUCT, null);

            ArgumentCaptor<GameIssueReportedEvent> published = ArgumentCaptor.captor();
            verify(eventPublisher, atLeastOnce()).publishEvent(published.capture());
            List<UUID> ids = published.getAllValues().stream()
                    .map(GameIssueReportedEvent::eventId)
                    .toList();
            assertThat(ids.get(1)).isEqualTo(ids.get(0));
            assertThat(ids.get(2)).isNotEqualTo(ids.get(0));
            assertThat(ids.get(3)).isNotEqualTo(ids.get(0));
        }
    }

    @Nested
    class ATeamThatCannotPlay {

        private final Game game = game(7L, null);
        private final LockedGame locked = locked(game);

        @Test
        void publishesTheTeamThatTheSenderCaptains() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked));
            when(gameSideService.getSidesByGameIds(Set.of(GAME_ID)))
                    .thenReturn(Map.of(GAME_ID, List.of(sideOf(60L), sideOf(61L))));
            when(gameLeagueTeams.captainOfLeagueTeamIds(principal)).thenReturn(Set.of(61L, 99L));

            report(GameIssueConcernType.TEAM_CANNOT_PLAY, "Too few of us");

            verify(eventPublisher)
                    .publishEvent(
                            sameEventAs(event(7L, null, GameIssueConcernType.TEAM_CANNOT_PLAY, 61L, "Too few of us")));
        }

        @Test
        void whenRefused_usesUpNoReport() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked));
            doThrow(new WrongStateException())
                    .when(gameActions)
                    .require(Set.of(GameQuestion.ofGame(GAME_ID, GameAction.REPORT_CANNOT_PLAY)), locked, principal);

            assertThatThrownBy(() -> report(GameIssueConcernType.TEAM_CANNOT_PLAY, null))
                    .isInstanceOf(WrongStateException.class);
            assertNothingHappened();
        }

        @Test
        void aGameThatIsGone_isNotFound() {
            when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> report(GameIssueConcernType.TEAM_CANNOT_PLAY, null))
                    .isInstanceOf(GameNotFoundException.class);
            assertNothingHappened();
        }

        private static GameSide sideOf(Long leagueTeamId) {
            GameSide side = new GameSide();
            side.setLeagueTeamId(leagueTeamId);
            return side;
        }
    }

    private void report(GameIssueConcernType concernType, String note) {
        service.reportGameIssue(new ReportGameIssueRequest(REQUEST_ID, GAME_ID, concernType, note), principal);
    }

    private void assertNothingHappened() {
        verify(rateLimiter, never()).tryConsumeOrThrow(anyString(), anyInt());
        verify(eventPublisher, never()).publishEvent(any());
    }

    private static GameIssueReportedEvent event(
            Long leagueId, Long groupId, GameIssueConcernType concernType, Long leagueTeamId, String note) {
        return new GameIssueReportedEvent(
                UUID.randomUUID(), GAME_ID, leagueId, groupId, REPORTER_ID, concernType, leagueTeamId, note);
    }

    private static Game game(Long leagueId, Long groupId) {
        Game game = new Game();
        game.setId(GAME_ID);
        LeagueOfGame.setLeagueId(game, leagueId);
        game.setGroupId(groupId);
        return game;
    }
}
