package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.competition.service.dto.LeagueGameCapabilities;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.RateLimitException;
import com.wilton.playground.league.exception.ScoreErrorCode;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.ScoreValidationException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.exception.TeamScoreException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate.GameLeagueLock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class GameResultServiceImplTest {

    private static final Long USER_ID = 10L;
    private static final Long OTHER_USER_ID = 20L;
    private static final Long GAME_ID = 100L;
    private static final Long LEAGUE_ID = 200L;
    private static final Long OTHER_LEAGUE_ID = 201L;
    private static final Long ORG_ID = 300L;
    private static final Long TEAM_INSTANCE_1_ID = 401L;
    private static final Long TEAM_INSTANCE_2_ID = 402L;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameResultAuditRepository gameResultAuditRepository;

    @Mock
    private TeamInstanceRepository teamInstanceRepository;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GameOutcomeService gameOutcomeService;

    @Mock
    private ParticipantMetadataService participantMetadataService;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private LeagueGameReadGate leagueGameReadGate;

    @Mock
    private GameLifecycleService gameLifecycleService;

    @Mock
    private LeaguePrincipalAttributes principalAttributes;

    @Mock
    private LeagueRateLimiter rateLimiter;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private LeagueService leagueService;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private GameResultServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameResultServiceImpl(
                gameRepository,
                gameResultRepository,
                teamInstanceRepository,
                leagueRepository,
                gameOutcomeService,
                participantMetadataService,
                permissionContext,
                principalAttributes,
                rateLimiter,
                eventPublisher,
                leagueGameReadGate,
                gameLifecycleService,
                gameResultAuditRepository,
                gameEventPublisher,
                leagueService,
                ownerArchiveGate);
        // An active league by default; Mockito would return null for the record.
        when(ownerArchiveGate.lockLeagueOfGame(any())).thenReturn(new GameLeagueLock(LEAGUE_ID, false));
        // The gate's authorize-before-reveal behaviour is covered by LeagueRuleZeroIntegrationTest; here it
        // loads the stubbed game, or reports it missing.
        when(leagueGameReadGate.requireReadableLeagueGame(any(), any())).thenAnswer(inv -> {
            Long gameId = inv.getArgument(0);
            return gameRepository.findById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        });
        doNothing().when(permissionContext).assertAllowed(any(), any(), any());
        when(gameResultRepository.save(any(GameResult.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static PlaygroundPrincipal principal() {
        return new PlaygroundPrincipal(
                USER_ID,
                "user10",
                "u10@example.com",
                "First",
                "Last",
                "User 10",
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private static PlaygroundPrincipal principalWithId(Long id) {
        return new PlaygroundPrincipal(
                id,
                "user-" + id,
                "u" + id + "@example.com",
                "First",
                "Last",
                "User " + id,
                Set.of(new SimpleGrantedAuthority("ROLE_USER")),
                Locale.US,
                new ConcurrentHashMap<>());
    }

    private Game leagueGame() {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(Instant.parse("2026-06-01T18:00:00Z"));
        game.setLeagueId(LEAGUE_ID);
        return game;
    }

    private League league() {
        League l = new League();
        l.setId(LEAGUE_ID);
        l.setOrganizationId(ORG_ID);
        l.setSlug("test-league");
        l.setName("Test League");
        l.setSportType(SportType.BASKETBALL);
        l.setVisibility(LeagueVisibility.PUBLIC);
        l.setTimezone("UTC");
        l.setCreatedByUserId(USER_ID);
        return l;
    }

    private TeamInstance teamInstance(Long id) {
        TeamInstance ti = new TeamInstance();
        ti.setId(id);
        return ti;
    }

    private List<TeamInstance> twoTeamInstances() {
        return List.of(teamInstance(TEAM_INSTANCE_1_ID), teamInstance(TEAM_INSTANCE_2_ID));
    }

    private void stubLeagueGame() {
        Game game = leagueGame();
        when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(game));
        when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(game));
        when(leagueRepository.findById(LEAGUE_ID)).thenReturn(Optional.of(league()));
        when(teamInstanceRepository.findByGame_IdIn(List.of(GAME_ID))).thenReturn(twoTeamInstances());
    }

    private void stubArchivedLeagueOfGame() {
        when(ownerArchiveGate.lockLeagueOfGame(GAME_ID)).thenReturn(new GameLeagueLock(LEAGUE_ID, true));
    }

    @Nested
    class Report {

        @Test
        void happyPath_savesResultAndPublishesEvent() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            GameResult result = service.report(GAME_ID, principal());

            assertThat(result.getReportedById()).isEqualTo(USER_ID);
            assertThat(result.getReportedAt()).isNotNull();
            assertThat(result.getConfirmedById()).isNull();
            assertThat(result.getConfirmedAt()).isNull();

            ArgumentCaptor<GameResultReportedEvent> captor = ArgumentCaptor.forClass(GameResultReportedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            GameResultReportedEvent event = captor.getValue();
            assertThat(event.gameId()).isEqualTo(GAME_ID);
            assertThat(event.leagueId()).isEqualTo(LEAGUE_ID);
            assertThat(event.reportedById()).isEqualTo(USER_ID);
        }

        @Test
        void locksLeagueThenGameThenReadGate() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            service.report(GAME_ID, principal());

            InOrder order = inOrder(ownerArchiveGate, gameRepository, leagueGameReadGate, gameResultRepository);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
            order.verify(gameResultRepository).findWithLockById(GAME_ID);
        }

        @Test
        void archived_captain_throwsLeagueArchived_resultRowNeverLocked() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_cancelledGame_throwsLeagueArchived_notNotReportable() {
            Game cancelled = leagueGame();
            cancelled.setGameStatus(GameStatus.CANCELLED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(cancelled));
            stubArchivedLeagueOfGame();

            assertThatThrownBy(() -> service.report(GAME_ID, principal())).isInstanceOf(LeagueArchivedException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.report(GAME_ID, principal())).isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameResultRepository, never()).save(any());
        }

        /** league_id never changes after insert, so this cannot happen; if it does, nothing is decided or written. */
        @Test
        void lockedGameInAnotherLeague_throwsIllegalState_nothingWritten() {
            stubLeagueGame();
            when(ownerArchiveGate.lockLeagueOfGame(GAME_ID)).thenReturn(new GameLeagueLock(OTHER_LEAGUE_ID, false));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Game " + GAME_ID + " is not in the league locked for it");

            verify(leagueGameReadGate, never()).requireReadableLeagueGame(any(), any());
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void report_publishesResultChanged() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            service.report(GAME_ID, principal());

            verify(gameEventPublisher).publishResultChanged(GAME_ID);
        }

        @Test
        void rejectedReport_doesNotPublishResultChanged() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.report(GAME_ID, principal())).isInstanceOf(ScoreNotEnteredException.class);

            verify(gameEventPublisher, never()).publishResultChanged(any());
        }

        @Test
        void forfeitedGame_throwsGameNotReportableWithoutWrite() {
            stubLeagueGame();
            gameRepository.findById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FORFEITED);

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOfSatisfying(GameNotReportableException.class, e -> {
                        assertThat(e.getGameStatus()).isEqualTo(GameStatus.FORFEITED);
                    });

            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void gameNotFound_throwsGameNotFoundException() {
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.report(GAME_ID, principal())).isInstanceOf(GameNotFoundException.class);

            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void cerbosDenial_throwsInsufficientLeagueRoleWithoutWrite() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class)
                    .satisfies(thrown -> assertThat(((InsufficientLeagueRoleException) thrown).getLeagueId())
                            .isEqualTo(LEAGUE_ID));

            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void deniedOnCancelledGame_throwsInsufficientLeagueRoleNotGameNotReportable() {
            Game cancelled = leagueGame();
            cancelled.setGameStatus(GameStatus.CANCELLED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(cancelled));
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void cancelledGame_throwsGameNotReportableWithoutWrite() {
            Game cancelled = leagueGame();
            cancelled.setGameStatus(GameStatus.CANCELLED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(cancelled));

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(GameNotReportableException.class)
                    .satisfies(thrown -> assertThat(((GameNotReportableException) thrown).getGameStatus())
                            .isEqualTo(GameStatus.CANCELLED));

            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void alreadyConfirmed_throwsGameResultAlreadyConfirmedException() {
            stubLeagueGame();
            GameResult confirmed = new GameResult();
            confirmed.setId(GAME_ID);
            confirmed.setReportedById(OTHER_USER_ID);
            confirmed.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            confirmed.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            confirmed.setConfirmedById(OTHER_USER_ID);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmed));

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(GameResultAlreadyConfirmedException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void noWinnerDerivable_throwsScoreNotEnteredException() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.report(GAME_ID, principal())).isInstanceOf(ScoreNotEnteredException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void reReportClearsConfirmedFields() {
            stubLeagueGame();
            GameResult existing = new GameResult();
            existing.setId(GAME_ID);
            existing.setReportedById(OTHER_USER_ID);
            existing.setReportedAt(Instant.parse("2026-06-01T19:00:00Z"));
            // Not confirmed yet
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(existing));
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            GameResult result = service.report(GAME_ID, principal());

            assertThat(result.getReportedById()).isEqualTo(USER_ID);
            assertThat(result.getConfirmedById()).isNull();
            assertThat(result.getConfirmedAt()).isNull();
            verify(gameResultRepository).save(existing);
        }
    }

    @Nested
    class ReportWithScore {

        private List<ReportWithScoreInput.TeamScore> twoValidTeamScores() {
            return List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 80),
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_2_ID, 75));
        }

        @Test
        void sportMismatch_throwsScoreValidationExceptionWithSportMismatchCode() {
            stubLeagueGame(); // BASKETBALL
            // FOOTBALL input vs BASKETBALL game
            ReportWithScoreInput scores = new ReportWithScoreInput.Football(twoValidTeamScores());

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(ScoreValidationException.class)
                    .satisfies(ex -> assertThat(((ScoreValidationException) ex).getCode())
                            .isEqualTo(ScoreErrorCode.SPORT_MISMATCH));

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void locksGameBeforeTheReadGate() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(twoValidTeamScores());

            service.reportWithScore(GAME_ID, scores, principal());

            InOrder order = inOrder(ownerArchiveGate, gameRepository, leagueGameReadGate, gameResultRepository);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
            order.verify(gameResultRepository).findWithLockById(GAME_ID);
        }

        @Test
        void archived_throwsLeagueArchived_noScoreWritten() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));
            ReportWithScoreInput valid = new ReportWithScoreInput.Basketball(twoValidTeamScores());
            ReportWithScoreInput threeTeams = new ReportWithScoreInput.Basketball(List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 80),
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_2_ID, 75),
                    new ReportWithScoreInput.TeamScore(999L, 60)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, valid, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));
            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, threeTeams, principal()))
                    .isInstanceOf(LeagueArchivedException.class);

            verifyNoInteractions(participantMetadataService);
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void cancelledGame_throwsGameNotReportableBeforeAnyScoreWrite() {
            Game cancelled = leagueGame();
            cancelled.setGameStatus(GameStatus.CANCELLED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(cancelled));
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(twoValidTeamScores());

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(GameNotReportableException.class);

            verifyNoInteractions(participantMetadataService);
            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void reportDenied_throwsInsufficientLeagueRoleBeforeAnyScoreWrite() {
            stubLeagueGame();
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(twoValidTeamScores());

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verifyNoInteractions(participantMetadataService);
            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void reportDeniedOnCancelledGame_throwsInsufficientLeagueRoleNotGameNotReportable() {
            Game cancelled = leagueGame();
            cancelled.setGameStatus(GameStatus.CANCELLED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(cancelled));
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(twoValidTeamScores());

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verifyNoInteractions(participantMetadataService);
            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void wrongTeamCount_oneEntry_throwsScoreValidationExceptionWithWrongTeamCountCode() {
            stubLeagueGame();
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(
                    List.of(new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 80)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(ScoreValidationException.class)
                    .satisfies(ex -> assertThat(((ScoreValidationException) ex).getCode())
                            .isEqualTo(ScoreErrorCode.WRONG_TEAM_COUNT));

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void wrongTeamCount_threeEntries_throwsScoreValidationExceptionWithWrongTeamCountCode() {
            stubLeagueGame();
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 80),
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_2_ID, 75),
                    new ReportWithScoreInput.TeamScore(999L, 60)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(ScoreValidationException.class)
                    .satisfies(ex -> assertThat(((ScoreValidationException) ex).getCode())
                            .isEqualTo(ScoreErrorCode.WRONG_TEAM_COUNT));
        }

        @Test
        void negativeScore_throwsTeamScoreExceptionWithNegativeScoreCode() {
            stubLeagueGame();
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, -1),
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_2_ID, 75)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(TeamScoreException.class)
                    .satisfies(ex -> {
                        TeamScoreException tse = (TeamScoreException) ex;
                        assertThat(tse.getCode()).isEqualTo(ScoreErrorCode.NEGATIVE_SCORE);
                        assertThat(tse.getTeamInstanceId()).isEqualTo(TEAM_INSTANCE_1_ID);
                    });
        }

        @Test
        void duplicateTeam_throwsTeamScoreExceptionWithDuplicateTeamCode() {
            stubLeagueGame();
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 80),
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 75)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(TeamScoreException.class)
                    .satisfies(ex ->
                            assertThat(((TeamScoreException) ex).getCode()).isEqualTo(ScoreErrorCode.DUPLICATE_TEAM));
        }

        @Test
        void teamNotOnGame_throwsTeamScoreExceptionWithTeamNotOnGameCode() {
            stubLeagueGame();
            Long unknownTeamInstanceId = 999L;
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 80),
                    new ReportWithScoreInput.TeamScore(unknownTeamInstanceId, 75)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(TeamScoreException.class)
                    .satisfies(ex -> {
                        TeamScoreException tse = (TeamScoreException) ex;
                        assertThat(tse.getCode()).isEqualTo(ScoreErrorCode.TEAM_NOT_ON_GAME);
                        assertThat(tse.getTeamInstanceId()).isEqualTo(unknownTeamInstanceId);
                    });
        }

        @Test
        void happyPath_updatesMetadataForEachTeamAndPerformsReport() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(twoValidTeamScores());

            GameResult result = service.reportWithScore(GAME_ID, scores, principal());

            verify(participantMetadataService).updateTeamAggregateScore(TEAM_INSTANCE_1_ID, SportType.BASKETBALL, 80);
            verify(participantMetadataService).updateTeamAggregateScore(TEAM_INSTANCE_2_ID, SportType.BASKETBALL, 75);

            assertThat(result.getReportedById()).isEqualTo(USER_ID);
            assertThat(result.getReportedAt()).isNotNull();
            verify(eventPublisher).publishEvent(any(GameResultReportedEvent.class));
        }
    }

    @Nested
    class Confirm {

        private Game finalizedGame;

        @BeforeEach
        void stubWinnerAndFinalize() {
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));
            finalizedGame = leagueGame();
            finalizedGame.setGameStatus(GameStatus.FINALIZED);
            when(gameLifecycleService.finalizeForConfirmedResult(GAME_ID)).thenReturn(finalizedGame);
        }

        private GameResult reportedBy(Long reporterId) {
            GameResult reported = new GameResult();
            reported.setId(GAME_ID);
            reported.setReportedById(reporterId);
            reported.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            return reported;
        }

        @Test
        void happyPath_savesConfirmedByFinalizesAndPublishesEvent() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));

            // Principal is not the reporter, and not an admin
            PlaygroundPrincipal confirmer = principalWithId(USER_ID);
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            ConfirmedGameResult confirmed = service.confirm(GAME_ID, confirmer);

            assertThat(confirmed.result().getConfirmedById()).isEqualTo(USER_ID);
            assertThat(confirmed.result().getConfirmedAt()).isNotNull();
            assertThat(confirmed.game()).isSameAs(finalizedGame);
            verify(gameLifecycleService).finalizeForConfirmedResult(GAME_ID);

            ArgumentCaptor<GameResultConfirmedEvent> captor = ArgumentCaptor.forClass(GameResultConfirmedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            assertThat(captor.getValue().gameId()).isEqualTo(GAME_ID);
            assertThat(captor.getValue().leagueId()).isEqualTo(LEAGUE_ID);
            assertThat(captor.getValue().confirmedById()).isEqualTo(USER_ID);
        }

        @Test
        void confirm_doesNotPublishResultChanged() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            service.confirm(GAME_ID, principalWithId(USER_ID));

            // GameResultsFinalizedEvent, published by the lifecycle service, already covers a confirm.
            verify(gameEventPublisher, never()).publishResultChanged(any());
        }

        @Test
        void locksGameBeforeResult_thenFinalizesAfterSave() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            service.confirm(GAME_ID, principal());

            InOrder order = inOrder(
                    ownerArchiveGate,
                    gameRepository,
                    leagueGameReadGate,
                    gameResultRepository,
                    gameLifecycleService,
                    eventPublisher);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
            order.verify(gameResultRepository).findWithLockById(GAME_ID);
            order.verify(gameResultRepository).save(any(GameResult.class));
            order.verify(gameLifecycleService).finalizeForConfirmedResult(GAME_ID);
            order.verify(eventPublisher).publishEvent(any(GameResultConfirmedEvent.class));
        }

        @Test
        void archived_adminConfirmingForCaptain_throwsLeagueArchived_resultRowNeverLocked() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.ADMIN));

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).save(any());
            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_noResultRow_throwsLeagueArchived_notNotReported() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal())).isInstanceOf(LeagueArchivedException.class);

            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).save(any());
            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal())).isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void missingGame_throwsGameNotFound() {
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal())).isInstanceOf(GameNotFoundException.class);

            verifyNoInteractions(leagueGameReadGate, gameLifecycleService);
        }

        @Test
        void readDenied_throwsGameNotFound_beforeConfirmCheck() {
            stubLeagueGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal())).isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), eq(PlaygroundResourceAction.CONFIRM));
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
        }

        @Test
        void confirmDenied_throwsInsufficientLeagueRole_beforeResultLock() {
            stubLeagueGame();
            doThrow(new AccessDeniedException("no"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.CONFIRM));

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
        }

        @Test
        void tiedScores_throwsScoreNotEnteredWithoutWrite() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.empty());
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(ScoreNotEnteredException.class);

            verify(gameResultRepository, never()).save(any());
            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @ParameterizedTest
        @EnumSource(
                value = GameStatus.class,
                names = {"CANCELLED", "FORFEITED", "FINALIZED"})
        void unreportableStatusWithUnconfirmedRow_throwsGameNotReportable(GameStatus status) {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(status);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOfSatisfying(GameNotReportableException.class, e -> {
                        assertThat(e.getGameStatus()).isEqualTo(status);
                    });

            verify(gameResultRepository, never()).save(any());
            verify(gameLifecycleService, never()).finalizeForConfirmedResult(any());
        }

        @Test
        void confirm_forfeitedGame_throwsGameNotReportable() {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FORFEITED);
            // A forfeit row is confirmed by construction.
            GameResult forfeitRow = reportedBy(OTHER_USER_ID);
            forfeitRow.setConfirmedById(OTHER_USER_ID);
            forfeitRow.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(forfeitRow));

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOfSatisfying(GameNotReportableException.class, e -> {
                        assertThat(e.getGameStatus()).isEqualTo(GameStatus.FORFEITED);
                    });

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void secondConfirmOnFinalizedGame_throwsAlreadyConfirmed_notGameNotReportable() {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FINALIZED);
            GameResult confirmed = reportedBy(OTHER_USER_ID);
            confirmed.setConfirmedById(OTHER_USER_ID);
            confirmed.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmed));

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(GameResultAlreadyConfirmedException.class);
        }

        @Test
        void noRowOnFinalizedGame_throwsNotReported_notGameNotReportable() {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FINALIZED);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(GameResultNotReportedException.class);
        }

        @Test
        void noReportYet_throwsGameResultNotReportedException() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(GameResultNotReportedException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void alreadyConfirmed_throwsGameResultAlreadyConfirmedException() {
            stubLeagueGame();
            GameResult confirmed = new GameResult();
            confirmed.setId(GAME_ID);
            confirmed.setReportedById(OTHER_USER_ID);
            confirmed.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            confirmed.setConfirmedById(OTHER_USER_ID);
            confirmed.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmed));

            assertThatThrownBy(() -> service.confirm(GAME_ID, principal()))
                    .isInstanceOf(GameResultAlreadyConfirmedException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void selfConfirmBlocked_throwsSelfConfirmBlockedException() {
            stubLeagueGame();
            GameResult reported = new GameResult();
            reported.setId(GAME_ID);
            reported.setReportedById(USER_ID); // same as confirmer
            reported.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reported));

            PlaygroundPrincipal selfConfirmer = principal(); // USER_ID
            // Not an org admin, no admin league role
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            assertThatThrownBy(() -> service.confirm(GAME_ID, selfConfirmer))
                    .isInstanceOf(SelfConfirmBlockedException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void adminOverrideAllowsSelfConfirm_viaOrgAdmin() {
            stubLeagueGame();
            GameResult reported = new GameResult();
            reported.setId(GAME_ID);
            reported.setReportedById(USER_ID);
            reported.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reported));

            PlaygroundPrincipal admin = principal(); // USER_ID, same as reporter
            // Is an org admin for the league's organization
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of(ORG_ID));
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            GameResult result = service.confirm(GAME_ID, admin).result();

            assertThat(result.getConfirmedById()).isEqualTo(USER_ID);
            verify(gameResultRepository).save(any());
        }

        @Test
        void adminOverrideAllowsSelfConfirm_viaLeagueAdminRole() {
            stubLeagueGame();
            GameResult reported = new GameResult();
            reported.setId(GAME_ID);
            reported.setReportedById(USER_ID);
            reported.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reported));

            PlaygroundPrincipal admin = principal(); // USER_ID, same as reporter
            // Has ADMIN league role for this league
            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.ADMIN));

            GameResult result = service.confirm(GAME_ID, admin).result();

            assertThat(result.getConfirmedById()).isEqualTo(USER_ID);
            verify(gameResultRepository).save(any());
        }

        @Test
        void usesPessimisticLock_callsFindWithLockByIdNotFindById() {
            stubLeagueGame();
            GameResult reported = new GameResult();
            reported.setId(GAME_ID);
            reported.setReportedById(OTHER_USER_ID);
            reported.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reported));

            when(principalAttributes.loadOrgAdminIds(USER_ID)).thenReturn(Set.of());
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of());

            service.confirm(GAME_ID, principal());

            verify(gameResultRepository).findWithLockById(GAME_ID);
            verify(gameResultRepository, never()).findById(GAME_ID);
        }
    }

    @Nested
    class Dispute {

        private GameResult reportedBy(Long reporterId) {
            GameResult reported = new GameResult();
            reported.setId(GAME_ID);
            reported.setReportedById(reporterId);
            reported.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            return reported;
        }

        private GameResult confirmedRow() {
            GameResult confirmed = reportedBy(OTHER_USER_ID);
            confirmed.setConfirmedById(OTHER_USER_ID);
            confirmed.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            return confirmed;
        }

        @Test
        void happyPath_auditsDeletesAndPublishesEvent_returningTheGame() {
            stubLeagueGame();
            GameResult reported = reportedBy(OTHER_USER_ID);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reported));
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.of(TEAM_INSTANCE_1_ID));

            Game returned = service.dispute(GAME_ID, "bad call", principal());

            assertThat(returned.getId()).isEqualTo(GAME_ID);
            ArgumentCaptor<GameResultAudit> auditCaptor = ArgumentCaptor.forClass(GameResultAudit.class);
            verify(gameResultAuditRepository).save(auditCaptor.capture());
            GameResultAudit audit = auditCaptor.getValue();
            assertThat(audit.getGameId()).isEqualTo(GAME_ID);
            assertThat(audit.getAction()).isEqualTo(GameResultAuditAction.DISPUTE);
            assertThat(audit.getActorId()).isEqualTo(USER_ID);
            assertThat(audit.getReason()).isEqualTo("bad call");
            assertThat(audit.getWinnerTeamInstanceId()).isEqualTo(TEAM_INSTANCE_1_ID);
            assertThat(audit.getSnapshot())
                    .containsEntry("reportedById", OTHER_USER_ID)
                    .containsEntry("winnerTeamInstanceId", TEAM_INSTANCE_1_ID);
            verify(gameResultRepository).delete(reported);

            ArgumentCaptor<GameResultDisputedEvent> captor = ArgumentCaptor.forClass(GameResultDisputedEvent.class);
            verify(eventPublisher).publishEvent(captor.capture());
            GameResultDisputedEvent event = captor.getValue();
            assertThat(event.gameId()).isEqualTo(GAME_ID);
            assertThat(event.leagueId()).isEqualTo(LEAGUE_ID);
            assertThat(event.disputedById()).isEqualTo(USER_ID);
            assertThat(event.reportedById()).isEqualTo(OTHER_USER_ID);
            assertThat(event.note()).isEqualTo("bad call");
        }

        @Test
        void dispute_publishesResultChanged() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));

            service.dispute(GAME_ID, null, principal());

            verify(gameEventPublisher).publishResultChanged(GAME_ID);
        }

        @Test
        void tiedScores_stillAuditsWithNullWinner() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));
            when(gameOutcomeService.getGameWinner(GAME_ID)).thenReturn(Optional.empty());

            service.dispute(GAME_ID, null, principal());

            ArgumentCaptor<GameResultAudit> auditCaptor = ArgumentCaptor.forClass(GameResultAudit.class);
            verify(gameResultAuditRepository).save(auditCaptor.capture());
            assertThat(auditCaptor.getValue().getWinnerTeamInstanceId()).isNull();
            assertThat(auditCaptor.getValue().getSnapshot()).doesNotContainKey("winnerTeamInstanceId");
        }

        @Test
        void followsLockFirstReadGatePermissionRateLimitRowLockOrder() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));

            service.dispute(GAME_ID, null, principal());

            InOrder order = inOrder(
                    ownerArchiveGate,
                    gameRepository,
                    leagueGameReadGate,
                    permissionContext,
                    rateLimiter,
                    gameResultRepository,
                    gameResultAuditRepository,
                    eventPublisher);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
            order.verify(permissionContext).assertAllowed(any(), any(), eq(PlaygroundResourceAction.DISPUTE));
            order.verify(rateLimiter).tryConsumeOrThrow(any(), eq(1));
            order.verify(gameResultRepository).findWithLockById(GAME_ID);
            order.verify(gameResultAuditRepository).save(any(GameResultAudit.class));
            order.verify(gameResultRepository).delete(any(GameResult.class));
            order.verify(eventPublisher).publishEvent(any(GameResultDisputedEvent.class));
        }

        @Test
        void dispute_archived_captain_throwsLeagueArchived_rateLimiterNeverCalled() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));

            assertThatThrownBy(() -> service.dispute(GAME_ID, "bad call", principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verifyNoInteractions(rateLimiter, gameResultAuditRepository);
            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).delete(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verifyNoInteractions(rateLimiter);
            verify(gameResultRepository, never()).delete(any());
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            stubLeagueGame();
            stubArchivedLeagueOfGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameResultRepository, never()).delete(any());
        }

        @Test
        void missingGame_throwsGameNotFound() {
            when(gameRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verifyNoInteractions(leagueGameReadGate, gameResultAuditRepository);
        }

        @Test
        void readDenied_throwsGameNotFound_beforeDisputeCheck() {
            stubLeagueGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(rateLimiter, never()).tryConsumeOrThrow(any(), eq(1));
            verify(gameResultRepository, never()).findWithLockById(any());
        }

        @Test
        void noReportYet_throwsGameResultNotReportedException() {
            stubLeagueGame();
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(GameResultNotReportedException.class);

            verify(gameResultRepository, never()).delete(any());
            verify(gameResultAuditRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void confirmedRow_throwsAlreadyConfirmed_evenWhenGameIsFinalized() {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FINALIZED);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmedRow()));

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(GameResultAlreadyConfirmedException.class);

            verify(gameResultRepository, never()).delete(any());
            verify(gameResultAuditRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @ParameterizedTest
        @EnumSource(
                value = GameStatus.class,
                names = {"CANCELLED", "FORFEITED", "FINALIZED"})
        void unreportableStatusWithUnconfirmedRow_throwsGameNotReportable(GameStatus status) {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(status);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(reportedBy(OTHER_USER_ID)));

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOfSatisfying(GameNotReportableException.class, e -> {
                        assertThat(e.getGameStatus()).isEqualTo(status);
                    });

            verify(gameResultRepository, never()).delete(any());
            verify(gameResultAuditRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void forfeitedGame_withItsConfirmedForfeitRow_throwsGameNotReportable_notAlreadyConfirmed() {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FORFEITED);
            GameResult forfeit = confirmedRow();
            forfeit.setForfeitWinnerTeamInstanceId(TEAM_INSTANCE_1_ID);
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(forfeit));

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(GameNotReportableException.class);

            verify(gameResultRepository, never()).delete(any());
        }

        @Test
        void rateLimited_propagatesRateLimitExceptionWithoutDelete() {
            stubLeagueGame();
            doThrow(new RateLimitException("rate limit exceeded", 3_600_000_000_000L))
                    .when(rateLimiter)
                    .tryConsumeOrThrow(any(), eq(1));

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(RateLimitException.class);

            verify(gameResultRepository, never()).delete(any());
            verify(eventPublisher, never()).publishEvent(any());
            // Cerbos was called before rate limiter
            InOrder order = inOrder(permissionContext, rateLimiter);
            order.verify(permissionContext).assertAllowed(any(), any(), any());
            order.verify(rateLimiter).tryConsumeOrThrow(any(), eq(1));
        }

        @Test
        void cerbosDenial_noRateLimitConsumedAndNoDelete() {
            stubLeagueGame();
            doThrow(new AccessDeniedException("denied")).when(permissionContext).assertAllowed(any(), any(), any());

            assertThatThrownBy(() -> service.dispute(GAME_ID, null, principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            InOrder order = inOrder(permissionContext, rateLimiter);
            order.verify(permissionContext).assertAllowed(any(), any(), any());
            // Rate limiter must never be called after Cerbos denial
            verify(rateLimiter, never()).tryConsumeOrThrow(any(), eq(1));
            verify(gameResultRepository, never()).delete(any());
        }
    }

    @Nested
    class VoidResult {

        /** A confirmed result on a FINALIZED game: the state void accepts. */
        private void stubConfirmedFinalizedGame() {
            stubLeagueGame();
            gameRepository.findWithLockById(GAME_ID).orElseThrow().setGameStatus(GameStatus.FINALIZED);
            GameResult confirmed = new GameResult();
            confirmed.setId(GAME_ID);
            confirmed.setReportedById(OTHER_USER_ID);
            confirmed.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            confirmed.setConfirmedById(OTHER_USER_ID);
            confirmed.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmed));
        }

        @Test
        void archived_admin_throwsLeagueArchived_nothingDeletedNothingUnfinalized() {
            stubConfirmedFinalizedGame();
            stubArchivedLeagueOfGame();

            assertThatThrownBy(() -> service.voidResult(GAME_ID, "Wrong scorer", principal()))
                    .isInstanceOfSatisfying(
                            LeagueArchivedException.class,
                            e -> assertThat(e.getLeagueId()).isEqualTo(LEAGUE_ID));

            verify(gameResultRepository, never()).findWithLockById(any());
            verify(gameResultRepository, never()).delete(any());
            verifyNoInteractions(gameResultAuditRepository, gameLifecycleService);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void archived_roleDenied_throwsInsufficientRole_notArchived() {
            stubConfirmedFinalizedGame();
            stubArchivedLeagueOfGame();
            doThrow(new AccessDeniedException("denied"))
                    .when(permissionContext)
                    .assertAllowed(any(), any(), eq(PlaygroundResourceAction.VOID));

            assertThatThrownBy(() -> service.voidResult(GAME_ID, "Wrong scorer", principal()))
                    .isInstanceOf(InsufficientLeagueRoleException.class);

            verify(gameResultRepository, never()).delete(any());
            verifyNoInteractions(gameLifecycleService);
        }

        @Test
        void archived_unreadableGame_throwsGameNotFound_notArchived() {
            stubConfirmedFinalizedGame();
            stubArchivedLeagueOfGame();
            doThrow(new GameNotFoundException(GAME_ID))
                    .when(leagueGameReadGate)
                    .requireReadableLeagueGame(any(), any());

            assertThatThrownBy(() -> service.voidResult(GAME_ID, "Wrong scorer", principal()))
                    .isInstanceOf(GameNotFoundException.class);

            verify(permissionContext, never()).assertAllowed(any(), any(), any());
            verify(gameResultRepository, never()).delete(any());
            verifyNoInteractions(gameLifecycleService);
        }

        @Test
        void locksLeagueBeforeGame() {
            stubConfirmedFinalizedGame();

            service.voidResult(GAME_ID, "Wrong scorer", principal());

            InOrder order = inOrder(ownerArchiveGate, gameRepository, leagueGameReadGate);
            order.verify(ownerArchiveGate).lockLeagueOfGame(GAME_ID);
            order.verify(gameRepository).findWithLockById(GAME_ID);
            order.verify(leagueGameReadGate).requireReadableLeagueGame(eq(GAME_ID), any());
        }
    }

    @Nested
    class ReportOnFinalizedGame {

        @Test
        void finalizedWithoutRow_throwsGameNotReportableWithoutWrite() {
            Game finalized = leagueGame();
            finalized.setGameStatus(GameStatus.FINALIZED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(finalized));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(GameNotReportableException.class)
                    .satisfies(thrown -> assertThat(((GameNotReportableException) thrown).getGameStatus())
                            .isEqualTo(GameStatus.FINALIZED));

            verify(gameResultRepository, never()).save(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void finalizedWithoutRow_reportWithScore_rejectsBeforeAnyScoreWrite() {
            Game finalized = leagueGame();
            finalized.setGameStatus(GameStatus.FINALIZED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(finalized));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.empty());
            ReportWithScoreInput scores = new ReportWithScoreInput.Basketball(List.of(
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_1_ID, 3),
                    new ReportWithScoreInput.TeamScore(TEAM_INSTANCE_2_ID, 1)));

            assertThatThrownBy(() -> service.reportWithScore(GAME_ID, scores, principal()))
                    .isInstanceOf(GameNotReportableException.class);

            verifyNoInteractions(participantMetadataService);
        }

        @Test
        void finalizedWithUnconfirmedRow_throwsGameNotReportable() {
            Game finalized = leagueGame();
            finalized.setGameStatus(GameStatus.FINALIZED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(finalized));
            GameResult unconfirmed = new GameResult();
            unconfirmed.setId(GAME_ID);
            unconfirmed.setReportedById(OTHER_USER_ID);
            unconfirmed.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(unconfirmed));

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(GameNotReportableException.class);

            verify(gameResultRepository, never()).save(any());
        }

        @Test
        void finalizedWithConfirmedRow_stillThrowsAlreadyConfirmed() {
            Game finalized = leagueGame();
            finalized.setGameStatus(GameStatus.FINALIZED);
            stubLeagueGame();
            when(gameRepository.findById(GAME_ID)).thenReturn(Optional.of(finalized));
            GameResult confirmed = new GameResult();
            confirmed.setId(GAME_ID);
            confirmed.setReportedById(OTHER_USER_ID);
            confirmed.setConfirmedById(OTHER_USER_ID);
            confirmed.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            when(gameResultRepository.findWithLockById(GAME_ID)).thenReturn(Optional.of(confirmed));

            assertThatThrownBy(() -> service.report(GAME_ID, principal()))
                    .isInstanceOf(GameResultAlreadyConfirmedException.class);
        }
    }

    @Nested
    class LeagueGameCapabilityLookup {

        private static final Long OTHER_GAME_ID = 101L;

        private Game gameIn(Long id, GameStatus status) {
            Game game = leagueGame();
            game.setId(id);
            game.setGameStatus(status);
            return game;
        }

        private GameResult row(Long id, Long reportedById, boolean confirmed) {
            GameResult row = new GameResult();
            row.setId(id);
            row.setReportedById(reportedById);
            row.setReportedAt(Instant.parse("2026-06-01T20:00:00Z"));
            if (confirmed) {
                row.setConfirmedById(OTHER_USER_ID);
                row.setConfirmedAt(Instant.parse("2026-06-02T10:00:00Z"));
            }
            return row;
        }

        /** Stubs the batch's reads: the games, their readable league, rows, and Cerbos allowing every action. */
        private void stubBatch(List<Game> games, List<GameResult> rows, boolean winnerDerivable) {
            when(gameRepository.findAllById(any())).thenReturn(games);
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of(LEAGUE_ID));
            when(leagueRepository.findAllById(any())).thenReturn(List.of(league()));
            when(gameResultRepository.findAllByIdIn(any())).thenReturn(rows);
            when(teamInstanceRepository.findByGame_IdIn(any())).thenReturn(List.of());
            when(permissionContext.leagueResource(any(League.class)))
                    .thenReturn(PermissionResource.builder()
                            .kind("league")
                            .id("league")
                            .build());
            Map<Long, Optional<Long>> winners = new HashMap<>();
            for (Game game : games) {
                when(permissionContext.gameResultResource(eq(game.getId()), any(), any()))
                        .thenReturn(PermissionResource.builder()
                                .kind("game_result")
                                .id(game.getId().toString())
                                .build());
                if (winnerDerivable) {
                    winners.put(game.getId(), Optional.of(TEAM_INSTANCE_1_ID));
                }
            }
            when(gameOutcomeService.getGameWinners(any())).thenReturn(winners);
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(inv -> {
                Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> allowed = new HashMap<>();
                for (PermissionActionsOnResource request : inv.<List<PermissionActionsOnResource>>getArgument(1)) {
                    Map<PlaygroundResourceAction, Boolean> verdicts = new HashMap<>();
                    for (PlaygroundResourceAction action : request.getResourceActions()) {
                        verdicts.put(action, true);
                    }
                    allowed.put(request.getResource(), verdicts);
                }
                return allowed;
            });
        }

        @Test
        void oneIsAllowedManyCall_memoisedAcrossRepeatedLookups() {
            PlaygroundPrincipal viewer = principal();
            stubBatch(List.of(gameIn(GAME_ID, GameStatus.SCHEDULED)), List.of(), false);

            for (int i = 0; i < 6; i++) {
                service.leagueGameCapabilities(Set.of(GAME_ID), viewer);
            }

            verify(permissionContext, times(1)).isAllowedMany(any(), anyList());
        }

        /**
         * The owner's first Cerbos batch parks a concurrent waiter on the owner's future, then fails with {@code
         * failure}. Asserts the waiter is released with that same throwable, the failed memo entry is gone and the
         * next lookup recomputes.
         */
        private void assertFailureReleasesWaiterAndAllowsRecompute(Throwable failure) throws InterruptedException {
            PlaygroundPrincipal viewer = principal();
            List<Game> games = List.of(gameIn(GAME_ID, GameStatus.SCHEDULED));
            stubBatch(games, List.of(), false);
            AtomicReference<Throwable> waiterFailure = new AtomicReference<>();
            AtomicReference<Thread> waiter = new AtomicReference<>();
            when(permissionContext.isAllowedMany(any(), anyList())).thenAnswer(inv -> {
                Thread thread = new Thread(() -> {
                    try {
                        service.leagueGameCapabilities(Set.of(GAME_ID), viewer);
                    } catch (Throwable e) {
                        waiterFailure.set(e);
                    }
                });
                waiter.set(thread);
                thread.start();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (thread.getState() != Thread.State.WAITING && System.nanoTime() < deadline) {
                    Thread.sleep(5);
                }
                throw failure;
            });

            assertThatThrownBy(() -> service.leagueGameCapabilities(Set.of(GAME_ID), viewer))
                    .isSameAs(failure);

            waiter.get().join(10_000);
            assertThat(waiter.get().isAlive()).as("waiter released").isFalse();
            assertThat(waiterFailure.get()).isSameAs(failure);
            ConcurrentMap<Long, CompletableFuture<LeagueGameCapabilities>> memo = viewer.getAttribute(
                    LeaguePrincipalAttributes.ATTR_LEAGUE_GAME_CAPABILITIES, ConcurrentHashMap::new);
            assertThat(memo).isEmpty();

            // The waiter shared the owner's failure instead of asking Cerbos itself.
            verify(permissionContext, times(1)).isAllowedMany(any(), anyList());

            // Re-stubbing would call the failing answer, so drop it first; the retry then sees a healthy Cerbos.
            reset(permissionContext);
            stubBatch(games, List.of(), false);
            assertThat(service.leagueGameCapabilities(Set.of(GAME_ID), viewer)).containsKey(GAME_ID);
            verify(permissionContext, times(1)).isAllowedMany(any(), anyList());
        }

        @Test
        void runtimeFailure_releasesWaiter_dropsMemoEntry_andNextCallRecomputes() throws InterruptedException {
            assertFailureReleasesWaiterAndAllowsRecompute(new IllegalStateException("cerbos down"));
        }

        @Test
        void errorFailure_releasesWaiter_dropsMemoEntry_andNextCallRecomputes() throws InterruptedException {
            assertFailureReleasesWaiterAndAllowsRecompute(new LinkageError("broken class"));
        }

        @Test
        void unreadableLeague_allFalse_noCerbos() {
            when(gameRepository.findAllById(any())).thenReturn(List.of(gameIn(GAME_ID, GameStatus.SCHEDULED)));
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of());

            Map<Long, LeagueGameCapabilities> result = service.leagueGameCapabilities(Set.of(GAME_ID), principal());

            assertThat(result).containsEntry(GAME_ID, LeagueGameCapabilities.NONE);
            verify(permissionContext, never()).isAllowedMany(any(), anyList());
        }

        @Test
        void nullPrincipal_allFalse_noCerbosNoLoads() {
            Map<Long, LeagueGameCapabilities> result = service.leagueGameCapabilities(Set.of(GAME_ID), null);

            assertThat(result).containsEntry(GAME_ID, LeagueGameCapabilities.NONE);
            verifyNoInteractions(permissionContext, gameRepository, leagueService);
        }

        @Test
        void casualGame_allFalse_noCerbos() {
            Game casual = gameIn(GAME_ID, GameStatus.SCHEDULED);
            casual.setLeagueId(null);
            when(gameRepository.findAllById(any())).thenReturn(List.of(casual));

            Map<Long, LeagueGameCapabilities> result = service.leagueGameCapabilities(Set.of(GAME_ID), principal());

            assertThat(result).containsEntry(GAME_ID, LeagueGameCapabilities.NONE);
            verify(permissionContext, never()).isAllowedMany(any(), anyList());
        }

        @Test
        void allArchivedBatch_allFlagsFalse_isAllowedManyNeverCalled() {
            League archived = league();
            archived.setStatus(LeagueStatus.ARCHIVED);
            stubBatch(
                    List.of(gameIn(GAME_ID, GameStatus.SCHEDULED), gameIn(OTHER_GAME_ID, GameStatus.SCHEDULED)),
                    List.of(),
                    true);
            when(leagueRepository.findAllById(any())).thenReturn(List.of(archived));

            Map<Long, LeagueGameCapabilities> result =
                    service.leagueGameCapabilities(Set.of(GAME_ID, OTHER_GAME_ID), principal());

            assertThat(result)
                    .containsEntry(GAME_ID, LeagueGameCapabilities.NONE)
                    .containsEntry(OTHER_GAME_ID, LeagueGameCapabilities.NONE);
            verify(permissionContext, never()).isAllowedMany(any(), anyList());
        }

        @Test
        @SuppressWarnings("unchecked")
        void mixedBatch_noCerbosResourceForTheArchivedGame_activeGameKeepsItsFlags() {
            Game archivedLeagueGame = gameIn(OTHER_GAME_ID, GameStatus.SCHEDULED);
            archivedLeagueGame.setLeagueId(OTHER_LEAGUE_ID);
            League archivedLeague = league();
            archivedLeague.setId(OTHER_LEAGUE_ID);
            archivedLeague.setStatus(LeagueStatus.ARCHIVED);
            stubBatch(List.of(gameIn(GAME_ID, GameStatus.SCHEDULED), archivedLeagueGame), List.of(), true);
            when(leagueService.readableLeagueIds(any(), any())).thenReturn(Set.of(LEAGUE_ID, OTHER_LEAGUE_ID));
            when(leagueRepository.findAllById(any())).thenReturn(List.of(league(), archivedLeague));

            Map<Long, LeagueGameCapabilities> result =
                    service.leagueGameCapabilities(Set.of(GAME_ID, OTHER_GAME_ID), principal());

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = ArgumentCaptor.forClass(List.class);
            verify(permissionContext).isAllowedMany(any(), captor.capture());
            assertThat(captor.getValue())
                    .filteredOn(request ->
                            "game_result".equals(request.getResource().getKind()))
                    .extracting(request -> request.getResource().getId())
                    .containsExactly(GAME_ID.toString());
            verify(permissionContext, never()).gameResultResource(eq(OTHER_GAME_ID), any(), any());
            verify(permissionContext, never())
                    .leagueResource(argThat((League league) -> OTHER_LEAGUE_ID.equals(league.getId())));
            assertThat(result)
                    .containsEntry(GAME_ID, new LeagueGameCapabilities(true, false, false, false, true, true))
                    .containsEntry(OTHER_GAME_ID, LeagueGameCapabilities.NONE);
        }

        @Test
        @SuppressWarnings("unchecked")
        void twoGamesSameLeague_oneLeagueResource_noDuplicateKey() {
            stubBatch(
                    List.of(gameIn(GAME_ID, GameStatus.SCHEDULED), gameIn(OTHER_GAME_ID, GameStatus.SCHEDULED)),
                    List.of(),
                    false);

            Map<Long, LeagueGameCapabilities> result =
                    service.leagueGameCapabilities(Set.of(GAME_ID, OTHER_GAME_ID), principal());

            ArgumentCaptor<List<PermissionActionsOnResource>> captor = ArgumentCaptor.forClass(List.class);
            verify(permissionContext).isAllowedMany(any(), captor.capture());
            assertThat(captor.getValue())
                    .filteredOn(request -> "league".equals(request.getResource().getKind()))
                    .hasSize(1);
            assertThat(captor.getValue())
                    .filteredOn(request ->
                            "game_result".equals(request.getResource().getKind()))
                    .hasSize(2);
            assertThat(result).containsKeys(GAME_ID, OTHER_GAME_ID);
        }

        @Test
        void scheduledGameWithoutRow_reportRescheduleForfeitTrue_rowDependentFlagsFalse() {
            stubBatch(List.of(gameIn(GAME_ID, GameStatus.SCHEDULED)), List.of(), true);

            LeagueGameCapabilities caps =
                    service.leagueGameCapabilities(Set.of(GAME_ID), principal()).get(GAME_ID);

            assertThat(caps).isEqualTo(new LeagueGameCapabilities(true, false, false, false, true, true));
        }

        @Test
        void reportedByViewer_confirmFalse_disputeTrue_reportFalse() {
            stubBatch(List.of(gameIn(GAME_ID, GameStatus.COMPLETE)), List.of(row(GAME_ID, USER_ID, false)), true);

            LeagueGameCapabilities caps =
                    service.leagueGameCapabilities(Set.of(GAME_ID), principal()).get(GAME_ID);

            assertThat(caps.reportResult()).isFalse();
            assertThat(caps.confirmResult()).as("self-confirm is blocked").isFalse();
            assertThat(caps.disputeResult()).isTrue();
        }

        @Test
        void reportedByViewerWhoIsLeagueAdmin_confirmTrue() {
            stubBatch(List.of(gameIn(GAME_ID, GameStatus.COMPLETE)), List.of(row(GAME_ID, USER_ID, false)), true);
            when(principalAttributes.loadLeagueRoles(USER_ID)).thenReturn(Map.of(LEAGUE_ID, LeagueRole.ADMIN));

            LeagueGameCapabilities caps =
                    service.leagueGameCapabilities(Set.of(GAME_ID), principal()).get(GAME_ID);

            assertThat(caps.confirmResult()).isTrue();
        }

        @Test
        void reportedByOther_noDerivableWinner_confirmFalse() {
            stubBatch(
                    List.of(gameIn(GAME_ID, GameStatus.COMPLETE)), List.of(row(GAME_ID, OTHER_USER_ID, false)), false);

            LeagueGameCapabilities caps =
                    service.leagueGameCapabilities(Set.of(GAME_ID), principal()).get(GAME_ID);

            assertThat(caps.confirmResult()).isFalse();
            assertThat(caps.disputeResult()).isTrue();
        }

        @Test
        void confirmedFinalizedGame_onlyVoidTrue() {
            stubBatch(List.of(gameIn(GAME_ID, GameStatus.FINALIZED)), List.of(row(GAME_ID, OTHER_USER_ID, true)), true);

            LeagueGameCapabilities caps =
                    service.leagueGameCapabilities(Set.of(GAME_ID), principal()).get(GAME_ID);

            assertThat(caps).isEqualTo(new LeagueGameCapabilities(false, false, false, true, false, false));
        }
    }
}
