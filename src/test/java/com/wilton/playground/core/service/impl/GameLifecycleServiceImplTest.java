package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.exception.GameEndBeforeStartException;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.exception.InsufficientGameRoleException;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameFinalizationHook;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class GameLifecycleServiceImplTest {
    private GameLifecycleService lifecycleService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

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

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
        lifecycleService = new GameLifecycleServiceImpl(
                gameRepository,
                permissionService,
                gameOwnershipResolver,
                gameEventPublisher,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                gameService,
                List.of(hookA, hookB),
                gameWriteGate);
    }

    @Nested
    class InternalSteps {

        @Test
        void finalizeForConfirmedResult_unfinalizeForVoidedResult_cancelForOwnerArchive_neverCallTheGate() {
            Game confirmed = createGame(1L, 1L, GameStatus.COMPLETE);
            Game voided = createGame(2L, 1L, GameStatus.FINALIZED);
            Game upcoming = createGame(3L, 1L, GameStatus.SCHEDULED);
            upcoming.setStartDate(Instant.parse("2026-03-02T12:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(confirmed));
            when(gameRepository.findWithLockById(2L)).thenReturn(Optional.of(voided));
            when(gameRepository.findWithLockByIdInOrderByIdAsc(List.of(3L))).thenReturn(List.of(upcoming));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeForConfirmedResult(1L);
            lifecycleService.unfinalizeForVoidedResult(2L, 9L);
            lifecycleService.cancelForOwnerArchive(List.of(3L), Instant.parse("2026-03-01T12:00:00Z"), 9L);

            assertThat(List.of(confirmed, voided, upcoming))
                    .extracting(Game::getGameStatus)
                    .containsExactly(GameStatus.FINALIZED, GameStatus.COMPLETE, GameStatus.CANCELLED);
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
            verify(gameEventPublisher)
                    .publishAfterCommit(argThat(e -> e instanceof GameResultsFinalizedEvent f
                            && f.gameId().equals(1L)));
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
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void finalizeForConfirmedResult_alreadyFinalized_throwsAndDoesNotPublish() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));

            assertThatThrownBy(() -> lifecycleService.finalizeForConfirmedResult(1L))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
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
            verify(gameEventPublisher)
                    .publishAfterCommit(argThat(e -> e instanceof GameResultsUnfinalizedEvent u
                            && u.gameId().equals(1L)));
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
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
            PlaygroundPrincipal owner = TestConstants.principal(1L);

            lifecycleService.unfinalizeGameResults(1L, owner);

            verify(hookA).beforeUnfinalize(1L, owner.id());
            verify(hookB).beforeUnfinalize(1L, owner.id());
        }

        @Test
        void unfinalizeGameResults_denied_doesNotInvokeHooks() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(3L)));

            verifyNoInteractions(hookA, hookB);
        }

        @Test
        void unfinalizeGameResults_hookThrows_propagatesAndDoesNotSaveOrPublish() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            doThrow(new IllegalStateException("boom")).when(hookA).beforeUnfinalize(any(), any());

            assertThatThrownBy(() -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L)))
                    .isInstanceOf(IllegalStateException.class);

            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void noHooks_unfinalizeStillWorks() {
            GameLifecycleService withoutHooks = new GameLifecycleServiceImpl(
                    gameRepository,
                    permissionService,
                    gameOwnershipResolver,
                    gameEventPublisher,
                    new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()),
                    gameService,
                    List.of(),
                    gameWriteGate);
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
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
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L));

            verify(gameRepository).findWithLockById(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void transitionsToInProgress() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Instant eventTime = Instant.parse("2025-06-01T12:30:00Z");
            Game result = lifecycleService.startGame(1L, eventTime, TestConstants.principal(1L));

            assertEquals(GameStatus.IN_PROGRESS, result.getGameStatus());
            assertEquals(eventTime, result.getStartDate());
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.START, true));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L));

            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.START);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.startGame(999L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void invalidStateTransition_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            assertThrows(
                    InvalidGameStatusTransitionException.class,
                    () -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void start_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void start_readOnly_permitted_throwsGameReadOnly_nothingSavedNothingPublished() {
            Game game = readOnlyLeagueGame(1L, GameStatus.SCHEDULED);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            assertReadOnly(() -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void start_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L, GameStatus.SCHEDULED);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.START);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(3L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void start_readOnly_inProgressGame_throwsGameReadOnly_notInvalidTransition() {
            readOnlyLeagueGame(1L, GameStatus.IN_PROGRESS);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            assertReadOnly(() -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void start_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            assertThatThrownBy(() -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }
    }

    @Nested
    class EndGame {

        @Test
        void endGame_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.endGame(1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(1L));

            verify(gameRepository).findWithLockById(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void transitionsToComplete() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Instant eventTime = Instant.parse("2025-06-01T14:00:00Z");
            Game result = lifecycleService.endGame(1L, eventTime, TestConstants.principal(1L));

            assertEquals(GameStatus.COMPLETE, result.getGameStatus());
            assertEquals(eventTime, result.getEndDate());
        }

        @Test
        void authorizationCheck_passesGameOwnershipEnricher() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);

            ArgumentCaptor<PermissionActionsOnResource> captor =
                    ArgumentCaptor.forClass(PermissionActionsOnResource.class);
            when(permissionService.hasPermission(any(PermissionPrincipal.class), captor.capture()))
                    .thenReturn(Map.of(PlaygroundResourceAction.END, true));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.endGame(1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(1L));

            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_owner_id"));
            assertTrue(captor.getValue().getResource().getAttributes().containsKey("game_editor_ids"));
        }

        @Test
        void denied_throwsAccessDeniedException() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.END);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.endGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.endGame(999L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void endDateBeforeStartDate_throwsGameEndBeforeStart() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            Instant endBeforeStart = Instant.parse("2025-05-01T00:00:00Z");

            assertThrows(
                    GameEndBeforeStartException.class,
                    () -> lifecycleService.endGame(1L, endBeforeStart, TestConstants.principal(1L)));
        }

        @Test
        void invalidStateTransition_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            assertThrows(
                    InvalidGameStatusTransitionException.class,
                    () -> lifecycleService.endGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void end_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.endGame(1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void end_readOnly_throwsGameReadOnly_beforeTheDateCheck() {
            Game game = readOnlyLeagueGame(1L, GameStatus.IN_PROGRESS);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            assertReadOnly(() ->
                    lifecycleService.endGame(1L, Instant.parse("2025-05-01T00:00:00Z"), TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.IN_PROGRESS);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void end_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L, GameStatus.IN_PROGRESS);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.END);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.endGame(
                            1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(3L)));
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void end_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThatThrownBy(() -> lifecycleService.endGame(
                            1L, Instant.parse("2025-06-01T14:00:00Z"), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }
    }

    @Nested
    class FinalizeGameResults {

        @Test
        void finalizeGameResults_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameRepository).findWithLockById(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void organizer_canFinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            assertTrue(result.isFinalized());
        }

        @Test
        void nonOrganizer_cannotFinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(3L)));
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.finalizeGameResults(999L, TestConstants.principal(1L)));
        }

        @Test
        void finalize_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void finalize_readOnly_completeGame_throwsGameReadOnly_noSave() {
            Game game = readOnlyLeagueGame(1L, GameStatus.COMPLETE);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L)));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void finalize_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L, GameStatus.COMPLETE);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(3L)));
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void finalize_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThatThrownBy(() -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void finalize_recordedGame_invalidTransition_nothingSaved() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertThatThrownBy(() -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L)))
                    .isInstanceOf(InvalidGameStatusTransitionException.class)
                    .extracting(e -> ((InvalidGameStatusTransitionException) e).getCurrentStatus())
                    .isEqualTo(GameStatus.COMPLETE);
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.COMPLETE);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void finalize_recordedGame_nonOrganizer_isAccessDenied_notInvalidTransition() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            game.setResultRecordedAt(Instant.parse("2025-06-01T14:00:00Z"));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(3L)));
            verify(gameRepository, never()).save(any());
        }

        @Test
        void finalize_plannedCompleteGame_unchanged() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verify(gameRepository).save(game);
            verify(gameEventPublisher).publishAfterCommit(any(GameResultsFinalizedEvent.class));
        }
    }

    @Nested
    class UnfinalizeGameResults {

        @Test
        void unfinalizeGameResults_loadsWithLock() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            verify(gameRepository).findWithLockById(1L);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void organizer_canUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            assertFalse(result.isFinalized());
        }

        @Test
        void nonOrganizer_cannotUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(3L)));
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.unfinalizeGameResults(999L, TestConstants.principal(1L)));
        }

        @Test
        void unfinalize_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, hookA);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(hookA).beforeUnfinalize(1L, 1L);
        }

        @Test
        void unfinalize_readOnly_hooksNeverRun() {
            Game game = readOnlyLeagueGame(1L, GameStatus.FINALIZED);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);

            assertReadOnly(() -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L)));
            verify(hookA, never()).beforeUnfinalize(any(), any());
            verify(hookB, never()).beforeUnfinalize(any(), any());
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.FINALIZED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void unfinalize_readOnly_permissionDenied_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L, GameStatus.FINALIZED);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(3L)));
            verifyNoInteractions(hookA, hookB, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void unfinalize_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            assertThatThrownBy(() -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService, hookA, hookB, gameEventPublisher);
            verify(gameRepository, never()).save(any());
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

            InOrder order = inOrder(gameRepository, gameService, permissionService);
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameService).isReadable(game, owner);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            order.verify(gameRepository).save(game);
            verify(gameRepository, never()).findById(any());
        }

        @Test
        void cancelGame_publishesGameCancelledEventOnce() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            game.setLeagueId(7L);
            stubParentLock(game, false);
            stubCancellable(game);

            Game result = lifecycleService.cancelGame(1L, "rain", TestConstants.principal(1L));

            assertThat(result.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            verify(gameEventPublisher)
                    .publishAfterCommit(argThat(e -> e instanceof GameCancelledEvent c
                            && c.gameId().equals(1L)
                            && c.leagueId().equals(7L)
                            && c.groupId() == null
                            && c.actorId().equals(1L)
                            && c.reason().equals("rain")));
            verifyNoMoreInteractions(gameEventPublisher);
        }

        @Test
        void cancelGame_checksCancelActionWithManagerAttributes() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            game.setGroupId(4L);
            game.setLeagueId(7L);
            stubParentLock(game, false);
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
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> lifecycleService.cancelGame(999L, null, TestConstants.principal(1L)))
                    .isInstanceOf(GameNotFoundException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
        }

        @Test
        void unreadableGame_throwsGameNotFound_beforeActionCheck() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameService.isReadable(eq(game), any())).thenReturn(false);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(3L)))
                    .isInstanceOf(GameNotFoundException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void cancelDenied_throwsInsufficientGameRole() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(game));
            when(gameService.isReadable(eq(game), any())).thenReturn(true);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.CANCEL);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(3L)))
                    .isInstanceOf(InsufficientGameRoleException.class)
                    .extracting(e -> ((InsufficientGameRoleException) e).getGameId())
                    .isEqualTo(1L);
            verifyNoInteractions(gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void notScheduled_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            stubCancellable(game);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(1L)))
                    .isInstanceOf(InvalidGameStatusTransitionException.class);
            verifyNoInteractions(gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void cancel_locksTheParentBeforeTheGame() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            stubCancellable(game);

            lifecycleService.cancelGame(1L, null, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
        }

        @Test
        void cancel_readOnly_afterReadAndCancelChecks_noEvent() {
            Game game = readOnlyLeagueGame(1L, GameStatus.SCHEDULED);
            stubCancellable(game);
            PlaygroundPrincipal owner = TestConstants.principal(1L);

            assertReadOnly(() -> lifecycleService.cancelGame(1L, "rain", owner));

            InOrder order = inOrder(gameService, permissionService);
            order.verify(gameService).isReadable(game, owner);
            order.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            assertThat(game.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void cancel_unreadable_readOnly_throwsGameNotFound_notReadOnly() {
            Game game = readOnlyLeagueGame(1L, GameStatus.SCHEDULED);
            when(gameService.isReadable(eq(game), any())).thenReturn(false);

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(3L)))
                    .isInstanceOf(GameNotFoundException.class);
            verifyNoInteractions(permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        @Test
        void cancel_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            stubCancellable(game);
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));

            assertThatThrownBy(() -> lifecycleService.cancelGame(1L, null, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(gameService, permissionService, gameEventPublisher);
            verify(gameRepository, never()).save(any());
        }

        private void stubCancellable(Game game) {
            when(gameRepository.findWithLockById(game.getId())).thenReturn(Optional.of(game));
            when(gameService.isReadable(eq(game), any())).thenReturn(true);
            stubOwnershipResolve(game.getId(), 1L);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
        }
    }

    @Nested
    class CancelForOwnerArchive {
        private static final Instant ARCHIVED_AT = Instant.parse("2026-03-01T12:00:00Z");
        private static final Long ACTOR_ID = 5L;
        private static final Long LEAGUE_ID = 7L;

        @Test
        void upcomingScheduledGames_cancelledInIdOrder_returnsTheirIds() {
            Game g1 = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            Game g2 = leagueGame(2L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(2)));
            stubLocked(List.of(1L, 2L), g1, g2);

            List<Long> result = lifecycleService.cancelForOwnerArchive(List.of(1L, 2L), ARCHIVED_AT, ACTOR_ID);

            assertThat(result).containsExactly(1L, 2L);
            assertThat(g1.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            assertThat(g2.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            InOrder order = inOrder(gameRepository);
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(List.of(1L, 2L));
            order.verify(gameRepository).save(g1);
            order.verify(gameRepository).save(g2);
        }

        @Test
        void decidesFromTheLockedRows_skipsStartedPastCancelledAndStartingAtTheArchive() {
            Game started = leagueGame(1L, GameStatus.IN_PROGRESS, ARCHIVED_AT.plus(Duration.ofDays(1)));
            Game past = leagueGame(2L, GameStatus.SCHEDULED, ARCHIVED_AT.minus(Duration.ofHours(1)));
            Game cancelled = leagueGame(3L, GameStatus.CANCELLED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            Game atTheArchive = leagueGame(4L, GameStatus.SCHEDULED, ARCHIVED_AT);
            List<Long> ids = List.of(1L, 2L, 3L, 4L);
            stubLocked(ids, started, past, cancelled, atTheArchive);

            List<Long> result = lifecycleService.cancelForOwnerArchive(ids, ARCHIVED_AT, ACTOR_ID);

            assertThat(result).isEmpty();
            assertThat(started.getGameStatus()).isEqualTo(GameStatus.IN_PROGRESS);
            assertThat(past.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            assertThat(cancelled.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            assertThat(atTheArchive.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verify(gameEventPublisher, never()).pushAfterCommit(any());
        }

        @Test
        void pushesGameCancelledToSubscribers_publishesNoApplicationEvent() {
            Game game = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            stubLocked(List.of(1L), game);
            ArgumentCaptor<GameSubscriptionEvent> captor = ArgumentCaptor.forClass(GameSubscriptionEvent.class);

            lifecycleService.cancelForOwnerArchive(List.of(1L), ARCHIVED_AT, ACTOR_ID);

            verify(gameEventPublisher).pushAfterCommit(captor.capture());
            assertThat(captor.getValue())
                    .isEqualTo(new GameCancelledEvent(1L, LEAGUE_ID, null, ACTOR_ID, null, ARCHIVED_AT));
            verify(gameEventPublisher, never()).publishAfterCommit(any());
            verifyNoMoreInteractions(gameEventPublisher);
        }

        @Test
        void noAuthorization_noReadCheck() {
            Game game = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            stubLocked(List.of(1L), game);

            lifecycleService.cancelForOwnerArchive(List.of(1L), ARCHIVED_AT, ACTOR_ID);

            verifyNoInteractions(permissionService, gameService, gameOwnershipResolver);
        }

        @Test
        void emptyIds_locksNothing() {
            List<Long> result = lifecycleService.cancelForOwnerArchive(List.of(), ARCHIVED_AT, ACTOR_ID);

            assertThat(result).isEmpty();
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void neverLoadsAGameBeforeTheLock() {
            Game game = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            stubLocked(List.of(1L), game);

            lifecycleService.cancelForOwnerArchive(List.of(1L), ARCHIVED_AT, ACTOR_ID);

            // The ordered locked finder is the only read: an earlier unlocked load would leave a managed, stale Game.
            verify(gameRepository).findWithLockByIdInOrderByIdAsc(List.of(1L));
            verify(gameRepository).save(game);
            verifyNoMoreInteractions(gameRepository);
        }

        @Test
        void joinsTheCallersTransactionOnly() throws NoSuchMethodException {
            Transactional transactional = GameLifecycleServiceImpl.class
                    .getMethod("cancelForOwnerArchive", Collection.class, Instant.class, Long.class)
                    .getAnnotation(Transactional.class);

            assertThat(transactional).isNotNull();
            assertThat(transactional.propagation()).isEqualTo(Propagation.MANDATORY);
        }

        private Game leagueGame(Long id, GameStatus status, Instant startDate) {
            Game game = createGame(id, 1L, status);
            game.setLeagueId(LEAGUE_ID);
            game.setStartDate(startDate);
            return game;
        }

        private void stubLocked(List<Long> ids, Game... lockedRows) {
            when(gameRepository.findWithLockByIdInOrderByIdAsc(ids)).thenReturn(List.of(lockedRows));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
        }
    }

    private Game createGame(Long id, Long createdBy, GameStatus status) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(status);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        game.setCreatedBy(createdBy);
        return game;
    }

    private Game readOnlyLeagueGame(Long id, GameStatus status) {
        Game game = createGame(id, 1L, status);
        game.setLeagueId(7L);
        when(gameRepository.findWithLockById(id)).thenReturn(Optional.of(game));
        stubParentLock(game, true);
        return game;
    }

    private void stubParentLock(Game game, boolean readOnly) {
        when(gameWriteGate.lockParentsOf(List.of(game.getId())))
                .thenReturn(parentLock(readOnly ? Set.of(game.getId()) : Set.of(), game));
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(GameReadOnlyException.class)
                .extracting(e -> ((GameReadOnlyException) e).getGameId())
                .isEqualTo(1L);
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
