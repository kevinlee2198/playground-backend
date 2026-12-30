package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static com.wilton.playground.core.service.GameParentLocks.lockedReadOnly;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.AudienceOfGame;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameFinalizationHook;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

class GameLifecycleServiceImplTest {
    private GameLifecycleService lifecycleService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameService gameService;

    @Mock
    private GameFinalizationHook hookA;

    @Mock
    private GameFinalizationHook hookB;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameActions gameActions;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        lifecycleService = new GameLifecycleServiceImpl(
                gameRepository,
                permissionService,
                gameOwnershipResolver,
                applicationEventPublisher,
                gameEventPublisher,
                new GamePermissionPrincipals(
                        _ -> new CommunityAccess(Set.of(), Set.of(), Set.of(), Set.of(), Set.of()), mock()),
                gameService,
                List.of(hookA, hookB),
                gameWriteGate,
                gameActions);
    }

    @Nested
    class InternalSteps {

        @Test
        void finalizeForConfirmedResult_unfinalizeForVoidedResult_neverCallTheGate() {
            Game confirmed = createGame(1L, 1L, GameStatus.COMPLETE);
            Game voided = createGame(2L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(confirmed));
            when(gameRepository.findWithLockById(2L)).thenReturn(Optional.of(voided));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeForConfirmedResult(1L);
            lifecycleService.unfinalizeForVoidedResult(2L, 9L);

            assertThat(List.of(confirmed, voided))
                    .extracting(Game::getGameStatus)
                    .containsExactly(GameStatus.FINALIZED, GameStatus.COMPLETE);
            verifyNoInteractions(gameWriteGate);
        }
    }

    @Nested
    class FinalizeForConfirmedResult {

        @Test
        void finalizeForConfirmedResult_movesScheduledToFinalized_withoutCerbos() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.finalizeForConfirmedResult(1L);

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verifyNoInteractions(permissionService);
            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(gameEventPublisher);
        }

        @Test
        void finalizeForConfirmedResult_locksGameFirst() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeForConfirmedResult(1L);

            InOrder order = inOrder(gameRepository);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameRepository).save(game);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void finalizeForConfirmedResult_missingGame_throwsResourceNotFound() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> lifecycleService.finalizeForConfirmedResult(999L))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void finalizeForConfirmedResult_alreadyFinalized_throwsAndDoesNotPublish() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));

            assertThatThrownBy(() -> lifecycleService.finalizeForConfirmedResult(1L))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }
    }

    @Nested
    class Forfeit {

        @Test
        void forfeit_movesTheGameToForfeited_andTellsItsPagesOnce_withoutTheGate() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.forfeit(1L);

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.FORFEITED);
            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(gameEventPublisher);
            verifyNoInteractions(gameWriteGate, permissionService);
        }

        @Test
        void forfeit_ofAGameThatHasEnded_keepsItsRealEnd() {
            Instant ended = Instant.parse("2025-06-01T13:30:00Z");
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            game.setStartedAt(game.getStartDate());
            game.setEndedAt(ended);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThat(lifecycleService.forfeit(1L).getEndedAt()).isEqualTo(ended);
        }

        @Test
        void forfeit_ofAGameWhoseStartIsAMomentAhead_doesNotEndItBeforeItStarted() {
            Instant started = Instant.now().plus(Duration.ofMinutes(1));
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartedAt(started);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThat(lifecycleService.forfeit(1L).getEndedAt()).isEqualTo(started);
        }
    }

    @Nested
    class UnfinalizeForVoidedResult {

        @Test
        void unfinalizeForVoidedResult_runsHooksThenUnfinalizes_withoutCerbos() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.unfinalizeForVoidedResult(1L, 9L);

            InOrder o = inOrder(gameRepository, hookA, hookB);
            o.verify(gameRepository).findWithLockById(1L);
            o.verify(hookA).beforeUnfinalize(1L, 9L);
            o.verify(hookB).beforeUnfinalize(1L, 9L);
            o.verify(gameRepository).save(game);
            assertThat(result.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            verifyNoInteractions(permissionService);
            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(gameEventPublisher);
        }

        @Test
        void unfinalizeForVoidedResult_missingGame_throwsResourceNotFound() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> lifecycleService.unfinalizeForVoidedResult(999L, 9L))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(hookA, hookB, gameEventPublisher);
        }
    }

    @Nested
    class FinalizationHooks {

        @Test
        void unfinalizeGameResults_invokesHooksWithPrincipalId() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            PlaygroundPrincipal owner = TestConstants.principal(1L);

            lifecycleService.unfinalizeGameResults(1L, owner);

            verify(hookA).beforeUnfinalize(1L, owner.id());
            verify(hookB).beforeUnfinalize(1L, owner.id());
        }

        @Test
        void unfinalizeGameResults_hookThrows_propagatesAndDoesNotSaveOrPublish() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            doThrow(new IllegalStateException("boom")).when(hookA).beforeUnfinalize(any(), any());

            assertThatThrownBy(() -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L)))
                    .isInstanceOf(IllegalStateException.class);

            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void noHooks_unfinalizeStillWorks() {
            GameLifecycleService withoutHooks = new GameLifecycleServiceImpl(
                    gameRepository,
                    permissionService,
                    gameOwnershipResolver,
                    applicationEventPublisher,
                    gameEventPublisher,
                    new GamePermissionPrincipals(
                            _ -> new CommunityAccess(Set.of(), Set.of(), Set.of(), Set.of(), Set.of()), mock()),
                    gameService,
                    List.of(),
                    gameWriteGate,
                    gameActions);
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = withoutHooks.unfinalizeGameResults(1L, TestConstants.principal(1L));

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
        }
    }

    @Nested
    class StartGame {

        @Test
        void startGame_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L));

            verify(gameWriteGate).lockForWrite(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void transitionsToInProgress() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Instant eventTime = Instant.parse("2025-06-01T12:30:00Z");
            Game result = lifecycleService.startGame(1L, eventTime, TestConstants.principal(1L));

            assertEquals(GameStatus.IN_PROGRESS, result.getGameStatus());
            assertEquals(eventTime, result.getStartedAt());
        }

        @Test
        void start_publishesTheApplicationEvent_andPushes() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.startGame(1L, Instant.parse("2025-06-01T12:30:00Z"), TestConstants.principal(1L));

            verify(applicationEventPublisher).publishEvent(sameEventAs(new GameStartedEvent(1L)));
            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.startGame(999L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void invalidStateTransition_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            assertThrows(
                    InvalidGameStatusTransitionException.class,
                    () -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void aStartInTheFuture_throwsWrongState() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            Instant tomorrow = Instant.now().plus(Duration.ofDays(1));

            assertThrows(
                    WrongStateException.class,
                    () -> lifecycleService.startGame(1L, tomorrow, TestConstants.principal(1L)));
        }

        @Test
        void start_locksTheParentThenTheGame_thenRequiresStart() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L));

            verifyRequiredAfterTheLocks(GameAction.START, game);
        }

        @Test
        void start_readOnly_permitted_throwsGameReadOnly_nothingSavedNothingPublished() {
            Game game = readOnlyLeagueGame(1L, GameStatus.SCHEDULED);

            assertReadOnly(() -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }
    }

    @Nested
    class EndGame {

        @Test
        void endGame_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartedAt(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.endGame(1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(1L));

            verify(gameWriteGate).lockForWrite(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void transitionsToComplete() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartedAt(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Instant eventTime = Instant.parse("2025-06-01T14:00:00Z");
            Game result = lifecycleService.endGame(1L, eventTime, TestConstants.principal(1L));

            assertEquals(GameStatus.COMPLETE, result.getGameStatus());
            assertEquals(eventTime, result.getEndedAt());
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.endGame(999L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void anEndInTheFuture_throwsWrongState() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartedAt(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            Instant tomorrow = Instant.now().plus(Duration.ofDays(1));

            assertThrows(
                    WrongStateException.class,
                    () -> lifecycleService.endGame(1L, tomorrow, TestConstants.principal(1L)));
        }

        @Test
        void endBeforeTheRealStart_throwsWrongState() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartedAt(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            Instant endBeforeStart = Instant.parse("2025-05-01T00:00:00Z");

            assertThrows(
                    WrongStateException.class,
                    () -> lifecycleService.endGame(1L, endBeforeStart, TestConstants.principal(1L)));
        }

        @Test
        void invalidStateTransition_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            assertThrows(
                    InvalidGameStatusTransitionException.class,
                    () -> lifecycleService.endGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void end_locksTheParentThenTheGame_thenRequiresEnd() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartedAt(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.endGame(1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(1L));

            verifyRequiredAfterTheLocks(GameAction.END, game);
        }

        @Test
        void end_readOnly_throwsGameReadOnly_beforeTheDateCheck() {
            Game game = readOnlyLeagueGame(1L, GameStatus.IN_PROGRESS);

            assertReadOnly(() ->
                    lifecycleService.endGame(1L, Instant.parse("2025-05-01T00:00:00Z"), TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.IN_PROGRESS);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }
    }

    @Nested
    class FinalizeGameResults {

        @Test
        void finalizeGameResults_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameWriteGate).lockForWrite(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void organizer_canFinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            assertTrue(result.isFinalized());
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.finalizeGameResults(999L, TestConstants.principal(1L)));
        }

        @Test
        void finalize_locksTheParentThenTheGame_thenRequiresFinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            verifyRequiredAfterTheLocks(GameAction.FINALIZE_RESULTS, game);
        }

        @Test
        void finalize_readOnly_completeGame_throwsGameReadOnly_noSave() {
            Game game = readOnlyLeagueGame(1L, GameStatus.COMPLETE);

            assertReadOnly(() -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void finalize_plannedCompleteGame_unchanged() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verify(gameRepository).save(game);
            verify(gameEventPublisher).pushGameChanged(1L);
        }
    }

    @Nested
    class UnfinalizeGameResults {

        @Test
        void unfinalizeGameResults_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameWriteGate).lockForWrite(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void organizer_canUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            assertFalse(result.isFinalized());
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.unfinalizeGameResults(999L, TestConstants.principal(1L)));
        }

        @Test
        void unfinalize_locksTheParentThenTheGame_thenRequiresUnfinalizeResults_beforeTheHooks() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            verifyRequiredAfterTheLocks(GameAction.UNFINALIZE_RESULTS, game)
                    .verify(hookA)
                    .beforeUnfinalize(1L, 1L);
        }

        @Test
        void unfinalize_readOnly_hooksNeverRun() {
            Game game = readOnlyLeagueGame(1L, GameStatus.FINALIZED);

            assertReadOnly(() -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L)));
            verify(hookA, never()).beforeUnfinalize(any(), any());
            verify(hookB, never()).beforeUnfinalize(any(), any());
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }
    }

    @Nested
    class CancelGame {

        @Test
        void cancelGame_locksGameFirst() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            stubCancellable(game);
            PlaygroundPrincipal owner = TestConstants.principal(1L);

            lifecycleService.cancelGame(1L, null, owner);

            InOrder order = inOrder(gameWriteGate, gameRepository, gameService, permissionService);
            order.verify(gameWriteGate).lockForWrite(1L);
            order.verify(gameService).isReadable(game, owner);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameRepository).save(game);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void cancel_publishesTheApplicationEvent_andPushes() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            stubCancellable(game);

            Game result = lifecycleService.cancelGame(1L, "rain", TestConstants.principal(1L));

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            verify(applicationEventPublisher).publishEvent(sameEventAs(new GameCancelledEvent(1L, 1L, "rain")));
            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void cancelGame_checksCancelActionWithManagerAttributes() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            game.setGroupId(4L);
            LeagueOfGame.setLeagueId(game, 7L);
            stubCancellable(game);
            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);

            lifecycleService.cancelGame(1L, null, TestConstants.principal(1L));

            verify(permissionService).hasPermission(any(PermissionPrincipal.class), captor.capture());
            assertThat(captor.getValue().getResourceActions()).containsExactly(PlaygroundResourceAction.CANCEL);
            assertThat(captor.getValue().getResource().getAttributes())
                    .containsKeys("game_owner_id", "game_editor_ids", "game_group_id", "game_league_id");
        }

        @Test
        void missingGame_throwsGameNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> lifecycleService.cancelGame(999L, null, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
        }

        @Test
        void unreadableGame_throwsGameNotFound_beforeActionCheck() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameService.isReadable(eq(game), any())).thenReturn(false);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(3L)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void cancelDenied_throwsAccessDenied() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameService.isReadable(eq(game), any())).thenReturn(true);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.CANCEL);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void notScheduled_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            stubCancellable(game);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(1L)))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void cancel_readOnly_afterReadAndCancelChecks_noEvent() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            LeagueOfGame.setLeagueId(game, 7L);
            stubCancellable(game);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(lockedReadOnly(game)));
            PlaygroundPrincipal owner = TestConstants.principal(1L);

            assertReadOnly(() -> lifecycleService.cancelGame(1L, "rain", owner));

            InOrder order = inOrder(gameService, permissionService);
            order.verify(gameService).isReadable(game, owner);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void cancel_unreadable_readOnly_throwsGameNotFound_notReadOnly() {
            Game game = readOnlyLeagueGame(1L, GameStatus.SCHEDULED);
            when(gameService.isReadable(eq(game), any())).thenReturn(false);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(3L)))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        private void stubCancellable(Game game) {
            when(gameWriteGate.lockForWrite(game.getId())).thenReturn(Optional.of(locked(game)));
            when(gameService.isReadable(eq(game), any())).thenReturn(true);
            stubOwnershipResolve(game.getId(), 1L);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
        }
    }

    private Game createGame(Long id, Long createdBy, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(status);
        AudienceOfGame.setAudience(game, GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    private Game readOnlyLeagueGame(Long id, GameStatus status) {
        Game game = createGame(id, 1L, status);
        LeagueOfGame.setLeagueId(game, 7L);
        LockedGame locked = lockedReadOnly(game);
        when(gameWriteGate.lockForWrite(id)).thenReturn(Optional.of(locked));
        doThrow(new GameReadOnlyException()).when(gameActions).require(any(), same(locked), any());
        return game;
    }

    private InOrder verifyRequiredAfterTheLocks(GameAction action, Game game) {
        InOrder order = inOrder(gameWriteGate, gameActions, hookA);
        order.verify(gameWriteGate).lockForWrite(1L);
        order.verify(gameActions)
                .require(eq(Set.of(GameQuestion.ofGame(1L, action))), lockOf(game), eq(TestConstants.principal(1L)));
        return order;
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(GameReadOnlyException.class);
    }

    private void stubOwnershipResolve(Long gameId, Long ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, true));
    }

    private void stubPermissionDenied(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, false));
    }
}
