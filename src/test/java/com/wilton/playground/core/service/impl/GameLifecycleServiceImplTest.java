package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static com.wilton.playground.core.service.GameParentLocks.lockedReadOnly;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.AudienceOfGame;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class GameLifecycleServiceImplTest {
    private GameLifecycleService lifecycleService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameActions gameActions;

    @Mock
    private GameCommands gameCommands;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        lifecycleService = new GameLifecycleServiceImpl(
                gameRepository,
                applicationEventPublisher,
                gameEventPublisher,
                new GameResultWriter(gameRepository, gameResultRepository),
                gameWriteGate,
                gameActions,
                gameCommands);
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

            lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameResultRepository).save(argThat(GameResult::isConfirmed));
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

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            verify(gameRepository).save(game);
            verify(gameEventPublisher).pushGameChanged(1L);
        }
    }

    @Nested
    class UnfinalizeGameResults {

        @Test
        void unfinalizeGameResults_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameWriteGate).lockForWrite(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void organizer_canUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            GameResult confirmed = new GameResult(1L);
            confirmed.confirm(1L, Instant.parse("2025-06-01T15:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameResultRepository.findWithLockById(1L)).thenReturn(Optional.of(confirmed));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            assertThat(confirmed.isConfirmed()).isFalse();
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.unfinalizeGameResults(999L, TestConstants.principal(1L)));
        }

        @Test
        void unfinalize_locksTheParentThenTheGame_thenRequiresUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            verifyRequiredAfterTheLocks(GameAction.UNFINALIZE_RESULTS, game);
        }

        @Test
        void unfinalize_takesTheConfirmationAway_andLeavesNoEmptyRow() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            GameResult result = new GameResult(1L) {
                @Override
                public boolean isNew() {
                    return false;
                }
            };
            result.confirm(1L, Instant.parse("2025-06-01T15:00:00Z"));
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameResultRepository.findWithLockById(1L)).thenReturn(Optional.of(result));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameResultRepository).delete(result);
        }

        @Test
        void unfinalize_readOnly_changesNothing() {
            Game game = readOnlyLeagueGame(1L, GameStatus.COMPLETE);

            assertReadOnly(() -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L)));
            verifyNoInteractions(gameResultRepository);
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }
    }

    @Nested
    class CancelGame {

        @Test
        void cancel_publishesTheApplicationEvent_andPushes() {
            Game game = scheduledGame();

            Game result = lifecycleService.cancelGame(1L, " rain ", TestConstants.principal(1L));

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            assertThat(result.getCancelNote()).isEqualTo("rain");
            verify(gameRepository).save(game);
            verify(applicationEventPublisher).publishEvent(sameEventAs(new GameCancelledEvent(1L, 1L)));
            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void aBlankNote_isNoNote() {
            scheduledGame();

            assertThat(lifecycleService
                            .cancelGame(1L, "  ", TestConstants.principal(1L))
                            .getCancelNote())
                    .isNull();
        }

        @Test
        void missingGame_throwsGameNotFound() {
            when(gameWriteGate.lockForWrite(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> lifecycleService.cancelGame(999L, null, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void cancel_locksTheParentThenTheGame_thenRequiresCancel() {
            Game game = scheduledGame();

            lifecycleService.cancelGame(1L, null, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameActions);
            order.verify(gameWriteGate).lockForWrite(1L);
            order.verify(gameActions)
                    .requirePermissionAndAskIfPossible(
                            eq(GameQuestion.ofGame(1L, GameAction.CANCEL)),
                            lockOf(game),
                            eq(TestConstants.principal(1L)));
        }

        @Test
        void aCancelledGame_keepsItsNote_andNobodyHearsOfIt() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            game.cancel("rain");
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));

            Game result = lifecycleService.cancelGame(1L, "snow", TestConstants.principal(1L));

            assertThat(result.getCancelNote()).isEqualTo("rain");
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        @Test
        void aGameThatIsNeitherPlannedNorCancelled_isRefused() {
            when(gameWriteGate.lockForWrite(1L))
                    .thenReturn(Optional.of(locked(createGame(1L, 1L, GameStatus.IN_PROGRESS))));

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(1L)))
                    .isInstanceOf(WrongStateException.class);
        }

        @Test
        void cancel_readOnly_throwsGameReadOnly_nothingSavedNothingPublished() {
            Game game = readOnlyLeagueGame(1L, GameStatus.SCHEDULED);
            doThrow(new GameReadOnlyException())
                    .when(gameActions)
                    .requirePermissionAndAskIfPossible(any(), any(), any());

            assertReadOnly(() -> lifecycleService.cancelGame(1L, "rain", TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher, gameEventPublisher);
        }

        private Game scheduledGame() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockForWrite(1L)).thenReturn(Optional.of(locked(game)));
            when(gameActions.requirePermissionAndAskIfPossible(any(), any(), any()))
                    .thenReturn(true);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            return game;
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

    private void verifyRequiredAfterTheLocks(GameAction action, Game game) {
        InOrder order = inOrder(gameWriteGate, gameActions);
        order.verify(gameWriteGate).lockForWrite(1L);
        order.verify(gameActions)
                .require(eq(Set.of(GameQuestion.ofGame(1L, action))), lockOf(game), eq(TestConstants.principal(1L)));
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(GameReadOnlyException.class);
    }
}
