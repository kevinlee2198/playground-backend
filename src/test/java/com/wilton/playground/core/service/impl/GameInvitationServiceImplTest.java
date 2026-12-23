package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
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
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.exception.AlreadyInvitedException;
import com.wilton.playground.core.exception.AlreadyParticipantException;
import com.wilton.playground.core.exception.GameCompleteException;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.exception.InvalidInvitationStatusException;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult;
import com.wilton.playground.core.service.dto.event.GameInvitationNotificationEvent;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.UserBlockedException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import com.wilton.playground.user.service.FollowService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;

class GameInvitationServiceImplTest {

    private GameInvitationService gameInvitationService;

    @Mock
    private GameInvitationRepository gameInvitationRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private GameOwnershipResolver gameOwnershipResolver;

    @Mock
    private GameParticipantUserIdResolver gameParticipantUserIdResolver;

    @Mock
    private FollowService followService;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameWriteGate.lockParentsOf(anyCollection()))
                .thenAnswer(inv -> GameParentLocks.writable(inv.getArgument(0)));
        gameInvitationService = new GameInvitationServiceImpl(
                gameInvitationRepository,
                gameRepository,
                playgroundUserRepository,
                permissionService,
                gameOwnershipResolver,
                gameParticipantUserIdResolver,
                followService,
                applicationEventPublisher,
                gameWriteGate,
                gameEventPublisher);
    }

    @Nested
    class SendInvitation {

        @Test
        void success_createsNewInvitationAndSendsNotification() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            PlaygroundPrincipal principal = TestConstants.principal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser inviteeUser = createUser(inviteeId);
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(inviteeUser));
            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(false);
            when(gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, inviteeId))
                    .thenReturn(Optional.empty());

            PlaygroundUser inviterRef = createUser(ownerId);
            PlaygroundUser inviteeRef = createUser(inviteeId);
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(inviterRef);
            when(playgroundUserRepository.getReferenceById(inviteeId)).thenReturn(inviteeRef);

            GameInvitation savedInvitation = createInvitation(10L, game, inviteeId, GameInvitationStatus.PENDING);
            savedInvitation.setInviter(inviterRef);
            savedInvitation.setInvitee(inviteeRef);
            when(gameInvitationRepository.save(any(GameInvitation.class))).thenReturn(savedInvitation);

            GameInvitation result = gameInvitationService.sendInvitation(gameId, inviteeId, principal);

            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(GameInvitationStatus.PENDING);
            verify(gameInvitationRepository).save(any(GameInvitation.class));
            verify(applicationEventPublisher).publishEvent(any(GameInvitationNotificationEvent.class));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(999L, 2L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void gameIsComplete_throwsGameCompleteException() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Game game = createGame(gameId);
            game.setGameStatus(GameStatus.COMPLETE);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(gameId, 2L, TestConstants.principal(ownerId)))
                    .isInstanceOf(GameCompleteException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void selfInvitation_returnsNull() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser selfUser = createUser(ownerId);
            when(playgroundUserRepository.findById(ownerId)).thenReturn(Optional.of(selfUser));

            GameInvitation result =
                    gameInvitationService.sendInvitation(gameId, ownerId, TestConstants.principal(ownerId));

            assertThat(result).isNull();
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void inviteeIsGameOwner_returnsNull() {
            Long gameId = 1L;
            Long principalId = 1L;
            Long gameOwnerId = 2L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, gameOwnerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser ownerUser = createUser(gameOwnerId);
            when(playgroundUserRepository.findById(gameOwnerId)).thenReturn(Optional.of(ownerUser));

            GameInvitation result =
                    gameInvitationService.sendInvitation(gameId, gameOwnerId, TestConstants.principal(principalId));

            assertThat(result).isNull();
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void inviteeIsGameEditor_returnsNull() {
            Long gameId = 1L;
            Long principalId = 1L;
            Long editorId = 3L;
            Long ownerId = 2L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            when(gameOwnershipResolver.resolve(gameId))
                    .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of(editorId)));
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser editorUser = createUser(editorId);
            when(playgroundUserRepository.findById(editorId)).thenReturn(Optional.of(editorUser));

            GameInvitation result =
                    gameInvitationService.sendInvitation(gameId, editorId, TestConstants.principal(principalId));

            assertThat(result).isNull();
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void userNotFound_throwsResourceNotFoundException() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(99L)).thenReturn(Optional.empty());

            assertThatThrownBy(
                            () -> gameInvitationService.sendInvitation(gameId, 99L, TestConstants.principal(ownerId)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void blockedByPrincipal_throwsUserBlockedException() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));

            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(true);

            assertThatThrownBy(() ->
                            gameInvitationService.sendInvitation(gameId, inviteeId, TestConstants.principal(ownerId)))
                    .isInstanceOf(UserBlockedException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void blockedByInvitee_throwsUserBlockedException() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(true);

            assertThatThrownBy(() ->
                            gameInvitationService.sendInvitation(gameId, inviteeId, TestConstants.principal(ownerId)))
                    .isInstanceOf(UserBlockedException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void alreadyParticipant_throwsAlreadyParticipantException() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of(inviteeId));
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(false);

            assertThatThrownBy(() ->
                            gameInvitationService.sendInvitation(gameId, inviteeId, TestConstants.principal(ownerId)))
                    .isInstanceOf(AlreadyParticipantException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void alreadyHasPendingInvitation_throwsAlreadyInvitedException() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(false);

            GameInvitation existingPending = createInvitation(5L, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, inviteeId))
                    .thenReturn(Optional.of(existingPending));

            assertThatThrownBy(() ->
                            gameInvitationService.sendInvitation(gameId, inviteeId, TestConstants.principal(ownerId)))
                    .isInstanceOf(AlreadyInvitedException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void reInviteAfterCancelled_reusesExistingRecordResetsToPendingClearsAcceptedDate() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            PlaygroundPrincipal principal = TestConstants.principal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(false);

            GameInvitation existingCancelled = createInvitation(5L, game, inviteeId, GameInvitationStatus.CANCELLED);
            existingCancelled.setAcceptedDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, inviteeId))
                    .thenReturn(Optional.of(existingCancelled));

            PlaygroundUser inviterRef = createUser(ownerId);
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(inviterRef);
            when(gameInvitationRepository.save(existingCancelled)).thenReturn(existingCancelled);

            GameInvitation result = gameInvitationService.sendInvitation(gameId, inviteeId, principal);

            assertThat(result).isNotNull();
            assertThat(existingCancelled.getStatus()).isEqualTo(GameInvitationStatus.PENDING);
            assertThat(existingCancelled.getAcceptedDate()).isNull();
            verify(gameInvitationRepository).save(existingCancelled);
            verify(applicationEventPublisher).publishEvent(any(GameInvitationNotificationEvent.class));
        }

        @Test
        void reInviteAfterAccepted_reusesExistingRecordResetsToPending() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long inviteeId = 2L;
            PlaygroundPrincipal principal = TestConstants.principal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(followService.isEitherUserBlocked(ownerId, inviteeId)).thenReturn(false);

            GameInvitation existingAccepted = createInvitation(5L, game, inviteeId, GameInvitationStatus.ACCEPTED);
            existingAccepted.setAcceptedDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, inviteeId))
                    .thenReturn(Optional.of(existingAccepted));

            PlaygroundUser inviterRef = createUser(ownerId);
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(inviterRef);
            when(gameInvitationRepository.save(existingAccepted)).thenReturn(existingAccepted);

            GameInvitation result = gameInvitationService.sendInvitation(gameId, inviteeId, principal);

            assertThat(result).isNotNull();
            assertThat(existingAccepted.getStatus()).isEqualTo(GameInvitationStatus.PENDING);
            assertThat(existingAccepted.getAcceptedDate()).isNull();
            verify(gameInvitationRepository).save(existingAccepted);
            verify(applicationEventPublisher).publishEvent(any(GameInvitationNotificationEvent.class));
        }

        @Test
        void send_locksTheParentBeforeTheGameLoad() {
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(createGame(1L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of());
            stubInvitable(1L, 1L, 2L);

            gameInvitationService.sendInvitation(1L, 2L, TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, gameInvitationRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameInvitationRepository).save(any(GameInvitation.class));
        }

        @Test
        void send_readOnly_finalizedGame_throwsGameReadOnly_notGameComplete() {
            Game game = readOnlyLeagueGame(1L);
            game.setGameStatus(GameStatus.FINALIZED);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);

            assertReadOnly(() -> gameInvitationService.sendInvitation(1L, 2L, TestConstants.principal(1L)));
            verify(gameInvitationRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void send_readOnly_notAnOrganizer_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.SEND_INVITATION);

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(1L, 2L, TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class);
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void send_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(createGame(1L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(1L, 2L, TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(gameInvitationRepository, never()).save(any());
        }
    }

    @Nested
    class SendInvitations {

        @Test
        void bulkWithPartialFailures_someSucceedSomeFailReturnsPerItemResults() {
            Long gameId = 1L;
            Long ownerId = 1L;
            Long successInviteeId = 2L;
            Long failInviteeId = 99L;
            PlaygroundPrincipal principal = TestConstants.principal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findWithLockById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            when(playgroundUserRepository.findById(successInviteeId))
                    .thenReturn(Optional.of(createUser(successInviteeId)));
            when(followService.isEitherUserBlocked(ownerId, successInviteeId)).thenReturn(false);
            when(gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, successInviteeId))
                    .thenReturn(Optional.empty());
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(createUser(ownerId));
            when(playgroundUserRepository.getReferenceById(successInviteeId)).thenReturn(createUser(successInviteeId));
            GameInvitation savedInvitation =
                    createInvitation(10L, game, successInviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.save(any(GameInvitation.class))).thenReturn(savedInvitation);

            when(playgroundUserRepository.findById(failInviteeId)).thenReturn(Optional.empty());

            SendGameInvitationsServiceResult result =
                    gameInvitationService.sendInvitations(gameId, List.of(successInviteeId, failInviteeId), principal);

            assertThat(result.results()).hasSize(2);

            var successItem = result.results().stream()
                    .filter(r -> r.userId().equals(successInviteeId))
                    .findFirst()
                    .orElseThrow();
            assertThat(successItem.invitation()).isNotNull();
            assertThat(successItem.error()).isNull();

            var failItem = result.results().stream()
                    .filter(r -> r.userId().equals(failInviteeId))
                    .findFirst()
                    .orElseThrow();
            assertThat(failItem.invitation()).isNull();
            assertThat(failItem.error()).isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(
                            () -> gameInvitationService.sendInvitations(999L, List.of(2L), TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void sendMany_databaseFailureForOnePerson_failsTheWholeCall() {
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(createGame(1L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of());
            stubInvitable(1L, 1L, 2L);
            stubInvitable(1L, 1L, 3L);
            when(gameInvitationRepository.findByGame_IdAndInvitee_Id(1L, 3L))
                    .thenThrow(new DataIntegrityViolationException("flush"));

            assertThatThrownBy(() ->
                            gameInvitationService.sendInvitations(1L, List.of(2L, 3L), TestConstants.principal(1L)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void sendMany_locksTheParentBeforeTheGameLoad() {
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(createGame(1L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of());
            stubInvitable(1L, 1L, 2L);

            gameInvitationService.sendInvitations(1L, List.of(2L), TestConstants.principal(1L));

            InOrder order = inOrder(gameWriteGate, gameRepository, gameInvitationRepository);
            order.verify(gameWriteGate).lockParentsOf(List.of(1L));
            order.verify(gameRepository).findWithLockById(1L);
            order.verify(gameInvitationRepository).save(any(GameInvitation.class));
        }

        @Test
        void sendMany_readOnly_noInvitationWritten_noNotification() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of());
            stubInvitable(1L, 1L, 2L);
            stubInvitable(1L, 1L, 3L);

            assertReadOnly(
                    () -> gameInvitationService.sendInvitations(1L, List.of(2L, 3L), TestConstants.principal(1L)));
            verify(gameInvitationRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void sendMany_readOnly_finalizedGame_throwsGameReadOnly_notGameComplete() {
            Game game = readOnlyLeagueGame(1L);
            game.setGameStatus(GameStatus.FINALIZED);
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);

            assertReadOnly(() -> gameInvitationService.sendInvitations(1L, List.of(2L), TestConstants.principal(1L)));
            verify(gameInvitationRepository, never()).save(any());
            verifyNoInteractions(applicationEventPublisher);
        }

        @Test
        void sendMany_readOnly_notAnOrganizer_throwsAccessDenied_notReadOnly() {
            readOnlyLeagueGame(1L);
            stubOwnershipResolve(1L, 1L);
            stubPermissionDenied(PlaygroundResourceAction.SEND_INVITATION);

            assertThatThrownBy(
                            () -> gameInvitationService.sendInvitations(1L, List.of(2L), TestConstants.principal(3L)))
                    .isInstanceOf(AccessDeniedException.class);
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void sendMany_lockedGameNotCoveredByThePreRead_throwsMismatch() {
            when(gameWriteGate.lockParentsOf(List.of(1L))).thenReturn(new GameParentLock(Map.of(), Set.of()));
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(createGame(1L)));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);

            assertThatThrownBy(
                            () -> gameInvitationService.sendInvitations(1L, List.of(2L), TestConstants.principal(1L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            verifyNoInteractions(permissionService);
            verify(gameInvitationRepository, never()).save(any());
        }
    }

    @Nested
    class GameUpdates {

        private final PlaygroundPrincipal owner = TestConstants.principal(1L);

        @BeforeEach
        void allowEverything() {
            when(gameRepository.findWithLockById(1L)).thenReturn(Optional.of(createGame(1L)));
            stubOwnershipResolve(1L, 1L);
            when(permissionService.hasPermission(
                            any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                    .thenReturn(Map.of(
                            PlaygroundResourceAction.SEND_INVITATION,
                            true,
                            PlaygroundResourceAction.CANCEL_INVITATION,
                            true));
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(1L)).thenReturn(Set.of());
            stubInvitable(1L, 1L, 2L);
            stubInvitable(1L, 1L, 3L);
        }

        @Test
        void sendInvitation_pushesOneGameUpdate_andNoneWhenNobodyIsInvited() {
            when(playgroundUserRepository.findById(1L)).thenReturn(Optional.of(createUser(1L)));

            gameInvitationService.sendInvitation(1L, 1L, owner);
            verifyNoInteractions(gameEventPublisher);

            gameInvitationService.sendInvitation(1L, 2L, owner);
            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void sendInvitations_pushesOneGameUpdateForAllOfThem_andNoneWhenNobodyIsInvited() {
            when(playgroundUserRepository.findById(1L)).thenReturn(Optional.of(createUser(1L)));

            gameInvitationService.sendInvitations(1L, List.of(1L, 99L), owner);
            verifyNoInteractions(gameEventPublisher);

            gameInvitationService.sendInvitations(1L, List.of(1L, 2L, 3L, 99L), owner);
            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void acceptInvitation_pushesOneGameUpdate_andNoneWhenItIsNoLongerPending() {
            stubPendingInvitation();

            gameInvitationService.acceptInvitation(10L, TestConstants.principal(2L));
            assertThatThrownBy(() -> gameInvitationService.acceptInvitation(10L, TestConstants.principal(2L)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void declineInvitation_pushesOneGameUpdate() {
            stubPendingInvitation();

            gameInvitationService.declineInvitation(10L, TestConstants.principal(2L));

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        @Test
        void cancelInvitation_pushesOneGameUpdate_andNoneWhenItIsNoLongerPending() {
            stubPendingInvitation();

            gameInvitationService.cancelInvitation(10L, owner);
            assertThatThrownBy(() -> gameInvitationService.cancelInvitation(10L, owner))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameEventPublisher).pushGameUpdated(1L);
        }

        private void stubPendingInvitation() {
            when(gameInvitationRepository.findWithLockById(10L))
                    .thenReturn(Optional.of(createInvitation(10L, createGame(1L), 2L, GameInvitationStatus.PENDING)));
        }
    }

    @Nested
    class InvitationAnswers {

        @Test
        void accept_decline_cancel_neverCallTheGate() {
            Game game = createGame(1L);
            game.setLeagueId(7L);
            GameInvitation toAccept = createInvitation(10L, game, 2L, GameInvitationStatus.PENDING);
            GameInvitation toDecline = createInvitation(11L, game, 2L, GameInvitationStatus.PENDING);
            GameInvitation toCancel = createInvitation(12L, game, 3L, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findWithLockById(10L)).thenReturn(Optional.of(toAccept));
            when(gameInvitationRepository.findWithLockById(11L)).thenReturn(Optional.of(toDecline));
            when(gameInvitationRepository.findWithLockById(12L)).thenReturn(Optional.of(toCancel));
            when(gameInvitationRepository.save(any(GameInvitation.class))).thenAnswer(inv -> inv.getArgument(0));
            stubOwnershipResolve(1L, 1L);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL_INVITATION);

            gameInvitationService.acceptInvitation(10L, TestConstants.principal(2L));
            gameInvitationService.declineInvitation(11L, TestConstants.principal(2L));
            gameInvitationService.cancelInvitation(12L, TestConstants.principal(1L));

            assertThat(List.of(toAccept, toCancel))
                    .extracting(GameInvitation::getStatus)
                    .containsExactly(GameInvitationStatus.ACCEPTED, GameInvitationStatus.CANCELLED);
            verify(gameInvitationRepository).delete(toDecline);
            verifyNoInteractions(gameWriteGate);
        }
    }

    @Nested
    class AcceptInvitation {

        @Test
        void success_setsStatusToAcceptedAndSetsAcceptedDate() {
            Long invitationId = 10L;
            Long inviteeId = 2L;
            PlaygroundPrincipal principal = TestConstants.principal(inviteeId);
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));
            when(gameInvitationRepository.save(invitation)).thenReturn(invitation);

            GameInvitation result = gameInvitationService.acceptInvitation(invitationId, principal);

            assertThat(result.getStatus()).isEqualTo(GameInvitationStatus.ACCEPTED);
            assertThat(result.getAcceptedDate()).isNotNull();
            verify(gameInvitationRepository).save(invitation);
        }

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameInvitationRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.acceptInvitation(999L, TestConstants.principal(2L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void wrongInvitee_throwsResourceNotFoundException() {
            Long invitationId = 10L;
            Long actualInviteeId = 2L;
            Long wrongUserId = 99L;
            Game game = createGame(1L);

            GameInvitation invitation =
                    createInvitation(invitationId, game, actualInviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() ->
                            gameInvitationService.acceptInvitation(invitationId, TestConstants.principal(wrongUserId)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void notPendingAccepted_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            Long inviteeId = 2L;
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() ->
                            gameInvitationService.acceptInvitation(invitationId, TestConstants.principal(inviteeId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void notPendingCancelled_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            Long inviteeId = 2L;
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.CANCELLED);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() ->
                            gameInvitationService.acceptInvitation(invitationId, TestConstants.principal(inviteeId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).save(any());
        }
    }

    @Nested
    class DeclineInvitation {

        @Test
        void success_deletesTheInvitationRecord() {
            Long invitationId = 10L;
            Long inviteeId = 2L;
            Game game = createGame(1L);
            PlaygroundPrincipal principal = TestConstants.principal(inviteeId);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));

            gameInvitationService.declineInvitation(invitationId, principal);

            verify(gameInvitationRepository).delete(invitation);
        }

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameInvitationRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.declineInvitation(999L, TestConstants.principal(2L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void wrongInvitee_throwsResourceNotFoundException() {
            Long invitationId = 10L;
            Long actualInviteeId = 2L;
            Long wrongUserId = 99L;
            Game game = createGame(1L);

            GameInvitation invitation =
                    createInvitation(invitationId, game, actualInviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() ->
                            gameInvitationService.declineInvitation(invitationId, TestConstants.principal(wrongUserId)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).delete(any());
        }

        @Test
        void notPending_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            Long inviteeId = 2L;
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() ->
                            gameInvitationService.declineInvitation(invitationId, TestConstants.principal(inviteeId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).delete(any());
        }
    }

    @Nested
    class CancelInvitation {

        @Test
        void success_setsStatusToCancelled() {
            Long invitationId = 10L;
            Long ownerId = 1L;
            Long gameId = 1L;
            PlaygroundPrincipal principal = TestConstants.principal(ownerId);
            Game game = createGame(gameId);
            Long inviteeId = 2L;

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL_INVITATION);
            when(gameInvitationRepository.save(invitation)).thenReturn(invitation);

            GameInvitation result = gameInvitationService.cancelInvitation(invitationId, principal);

            assertThat(result.getStatus()).isEqualTo(GameInvitationStatus.CANCELLED);
            verify(gameInvitationRepository).save(invitation);
        }

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameInvitationRepository.findWithLockById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.cancelInvitation(999L, TestConstants.principal(1L)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notPending_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            Long ownerId = 1L;
            Long gameId = 1L;
            Game game = createGame(gameId);
            Long inviteeId = 2L;

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findWithLockById(invitationId)).thenReturn(Optional.of(invitation));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL_INVITATION);

            assertThatThrownBy(() ->
                            gameInvitationService.cancelInvitation(invitationId, TestConstants.principal(ownerId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).save(any());
        }
    }

    @Nested
    class GetGameInvitations {

        @Test
        void withStatusFilter_delegatesToFindByGame_IdAndStatus() {
            Long gameId = 1L;
            GameInvitationStatus status = GameInvitationStatus.PENDING;
            Scrollable scrollable = Scrollable.ofSize(10);
            Window<GameInvitation> expectedWindow = Window.from(List.of(), p -> ScrollPosition.offset());

            when(gameInvitationRepository.findByGame_IdAndStatus(
                            gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(expectedWindow);

            Window<GameInvitation> result = gameInvitationService.getGameInvitations(gameId, status, scrollable);

            assertThat(result).isEqualTo(expectedWindow);
            verify(gameInvitationRepository)
                    .findByGame_IdAndStatus(
                            gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
            verify(gameInvitationRepository, never()).findByGame_Id(any(), any(), any(), any());
        }

        @Test
        void withoutStatusFilter_delegatesToFindByGame_Id() {
            Long gameId = 1L;
            Scrollable scrollable = Scrollable.ofSize(10);
            Window<GameInvitation> expectedWindow = Window.from(List.of(), p -> ScrollPosition.offset());

            when(gameInvitationRepository.findByGame_Id(
                            gameId, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(expectedWindow);

            Window<GameInvitation> result = gameInvitationService.getGameInvitations(gameId, null, scrollable);

            assertThat(result).isEqualTo(expectedWindow);
            verify(gameInvitationRepository)
                    .findByGame_Id(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
            verify(gameInvitationRepository, never()).findByGame_IdAndStatus(any(), any(), any(), any(), any());
        }
    }

    @Nested
    class GetViewerInvitationsByGameIds {

        @Test
        void nullUserId_returnsEmptyMap() {
            Map<Long, GameInvitation> result =
                    gameInvitationService.getViewerInvitationsByGameIds(Set.of(1L, 2L), null);

            assertThat(result).isEmpty();
            verify(gameInvitationRepository, never())
                    .findByGame_IdInAndInvitee_IdAndStatusIn(any(), any(), any(), any(), any(), any());
        }

        @Test
        void emptyGameIds_returnsEmptyMap() {
            Map<Long, GameInvitation> result = gameInvitationService.getViewerInvitationsByGameIds(Set.of(), 1L);

            assertThat(result).isEmpty();
            verify(gameInvitationRepository, never())
                    .findByGame_IdInAndInvitee_IdAndStatusIn(any(), any(), any(), any(), any(), any());
        }

        @Test
        void prioritizesPendingOverAcceptedWhenBothExistForSameGame() {
            Long gameId = 1L;
            Long userId = 1L;
            Game game = createGame(gameId);

            GameInvitation pendingInvitation = createInvitation(10L, game, userId, GameInvitationStatus.PENDING);
            GameInvitation acceptedInvitation = createInvitation(11L, game, userId, GameInvitationStatus.ACCEPTED);

            List<GameInvitationStatus> statuses = List.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findByGame_IdInAndInvitee_IdAndStatusIn(
                            eq(Set.of(gameId)), eq(userId), eq(statuses), any(), any(), any()))
                    .thenReturn(
                            Window.from(List.of(acceptedInvitation, pendingInvitation), p -> ScrollPosition.offset()));

            Map<Long, GameInvitation> result =
                    gameInvitationService.getViewerInvitationsByGameIds(Set.of(gameId), userId);

            assertThat(result).hasSize(1);
            assertThat(result.get(gameId).getStatus()).isEqualTo(GameInvitationStatus.PENDING);
        }
    }

    @Nested
    class GetInvitationsByIds {

        @Test
        void nullIds_returnsEmptyList() {
            List<GameInvitation> result = gameInvitationService.getInvitationsByIds(null);

            assertThat(result).isEmpty();
            verify(gameInvitationRepository, never()).findAllById(any());
        }

        @Test
        void emptyIds_returnsEmptyList() {
            List<GameInvitation> result = gameInvitationService.getInvitationsByIds(Set.of());

            assertThat(result).isEmpty();
            verify(gameInvitationRepository, never()).findAllById(any());
        }

        @Test
        void withIds_delegatesToFindAllById() {
            Set<Long> ids = Set.of(1L, 2L, 3L);
            Game game = createGame(1L);
            List<GameInvitation> expectedInvitations = List.of(
                    createInvitation(1L, game, 1L, GameInvitationStatus.PENDING),
                    createInvitation(2L, game, 2L, GameInvitationStatus.ACCEPTED));

            when(gameInvitationRepository.findAllById(ids)).thenReturn(expectedInvitations);

            List<GameInvitation> result = gameInvitationService.getInvitationsByIds(ids);

            assertThat(result).isEqualTo(expectedInvitations);
            verify(gameInvitationRepository).findAllById(ids);
        }
    }

    private Game createGame(Long id) {
        Game game = new Game();
        game.setId(id);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        game.setStartDate(Instant.parse("2025-06-01T12:00:00Z"));
        return game;
    }

    private GameInvitation createInvitation(Long id, Game game, Long inviteeId, GameInvitationStatus status) {
        PlaygroundUser invitee = createUser(inviteeId);
        GameInvitation invitation = new GameInvitation();
        invitation.setId(id);
        invitation.setGame(game);
        invitation.setInvitee(invitee);
        invitation.setStatus(status);
        return invitation;
    }

    private PlaygroundUser createUser(Long userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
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

    private void stubInvitable(Long gameId, Long inviterId, Long inviteeId) {
        when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
        when(followService.isEitherUserBlocked(inviterId, inviteeId)).thenReturn(false);
        when(gameInvitationRepository.findByGame_IdAndInvitee_Id(gameId, inviteeId))
                .thenReturn(Optional.empty());
        when(playgroundUserRepository.getReferenceById(inviterId)).thenReturn(createUser(inviterId));
        when(playgroundUserRepository.getReferenceById(inviteeId)).thenReturn(createUser(inviteeId));
        when(gameInvitationRepository.save(any(GameInvitation.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Game readOnlyLeagueGame(Long id) {
        Game game = createGame(id);
        game.setLeagueId(7L);
        when(gameRepository.findWithLockById(id)).thenReturn(Optional.of(game));
        when(gameWriteGate.lockParentsOf(List.of(id))).thenReturn(parentLock(Set.of(id), game));
        return game;
    }

    private static void assertReadOnly(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(GameReadOnlyException.class)
                .extracting(e -> ((GameReadOnlyException) e).getGameId())
                .isEqualTo(1L);
    }
}
