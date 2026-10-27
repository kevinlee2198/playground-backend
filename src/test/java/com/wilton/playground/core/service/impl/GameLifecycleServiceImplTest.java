package com.wilton.playground.core.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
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
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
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
    private GameEventPublisher gameEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        lifecycleService = new GameLifecycleServiceImpl(
                gameRepository,
                permissionService,
                gameOwnershipResolver,
                gameEventPublisher,
                new GamePermissionPrincipals(userId -> new GroupAccess(Set.of(), Set.of()), userId -> Set.of()));
    }

    @Nested
    class StartGame {

        @Test
        void transitionsToInProgress() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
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
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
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
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.START);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.startGame(999L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void invalidStateTransition_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.START);

            assertThrows(
                    InvalidGameStatusTransitionException.class,
                    () -> lifecycleService.startGame(1L, Instant.now(), TestConstants.principal(1L)));
        }
    }

    @Nested
    class EndGame {

        @Test
        void transitionsToComplete() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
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
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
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
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.END);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.endGame(1L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void notFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.endGame(999L, Instant.now(), TestConstants.principal(1L)));
        }

        @Test
        void endDateBeforeStartDate_throwsIllegalArgument() {
            Game game = createGame(1L, 1L, GameStatus.IN_PROGRESS);
            game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            Instant endBeforeStart = Instant.parse("2025-05-01T00:00:00Z");

            assertThrows(
                    IllegalArgumentException.class,
                    () -> lifecycleService.endGame(1L, endBeforeStart, TestConstants.principal(1L)));
        }

        @Test
        void invalidStateTransition_throwsInvalidGameStatusTransition() {
            Game game = createGame(1L, 1L, GameStatus.SCHEDULED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.END);

            assertThrows(
                    InvalidGameStatusTransitionException.class,
                    () -> lifecycleService.endGame(1L, Instant.now(), TestConstants.principal(1L)));
        }
    }

    @Nested
    class FinalizeGameResults {

        @Test
        void organizer_canFinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.finalizeGameResults(1L, TestConstants.principal(1L));

            assertTrue(result.isFinalized());
        }

        @Test
        void nonOrganizer_cannotFinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.COMPLETE);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.finalizeGameResults(1L, TestConstants.principal(3L)));
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.finalizeGameResults(999L, TestConstants.principal(1L)));
        }
    }

    @Nested
    class UnfinalizeGameResults {

        @Test
        void organizer_canUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.UPDATE);
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));

            Game result = lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(1L));

            assertFalse(result.isFinalized());
        }

        @Test
        void nonOrganizer_cannotUnfinalizeResults() {
            Game game = createGame(1L, 1L, GameStatus.FINALIZED);
            when(gameRepository.findById(1L)).thenReturn(Optional.of(game));
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.UPDATE);

            assertThrows(
                    AccessDeniedException.class,
                    () -> lifecycleService.unfinalizeGameResults(1L, TestConstants.principal(3L)));
        }

        @Test
        void gameNotFound_throwsResourceNotFound() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class,
                    () -> lifecycleService.unfinalizeGameResults(999L, TestConstants.principal(1L)));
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
