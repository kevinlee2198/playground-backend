package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.AlreadyInvitedException;
import com.wilton.playground.common.exception.AlreadyParticipantException;
import com.wilton.playground.common.exception.GameCompleteException;
import com.wilton.playground.common.exception.InvalidInvitationStatusException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.UserBlockedException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameInvitationService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.dto.SendGameInvitationsServiceResult;
import com.wilton.playground.notification.service.NotificationService;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FriendshipRepository;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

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
    private FriendshipRepository friendshipRepository;

    @Mock
    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameInvitationService = new GameInvitationServiceImpl(
                gameInvitationRepository,
                gameRepository,
                playgroundUserRepository,
                permissionService,
                gameOwnershipResolver,
                gameParticipantUserIdResolver,
                friendshipRepository,
                notificationService);
    }

    @Nested
    class SendInvitation {

        @Test
        void success_createsNewInvitationAndSendsNotification() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            PlaygroundPrincipal principal = createPrincipal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser inviteeUser = createUser(inviteeId);
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(inviteeUser));
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            inviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(gameInvitationRepository.findByGameIdAndInviteeId(gameId, inviteeId))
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
            verify(notificationService).createNotification(any(CreateNotificationRequest.class), eq(principal));
        }

        @Test
        void gameNotFound_throwsResourceNotFoundException() {
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(999L, "invitee1", createPrincipal("owner1")))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void gameIsComplete_throwsGameCompleteException() {
            Long gameId = 1L;
            String ownerId = "owner1";
            Game game = createGame(gameId);
            game.setGameStatus(GameStatus.COMPLETE);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(gameId, "invitee1", createPrincipal(ownerId)))
                    .isInstanceOf(GameCompleteException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void selfInvitation_returnsNull() {
            Long gameId = 1L;
            String ownerId = "owner1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser selfUser = createUser(ownerId);
            when(playgroundUserRepository.findById(ownerId)).thenReturn(Optional.of(selfUser));

            GameInvitation result = gameInvitationService.sendInvitation(gameId, ownerId, createPrincipal(ownerId));

            assertThat(result).isNull();
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void inviteeIsGameOwner_returnsNull() {
            Long gameId = 1L;
            String principalId = "user1";
            String gameOwnerId = "owner1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, gameOwnerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser ownerUser = createUser(gameOwnerId);
            when(playgroundUserRepository.findById(gameOwnerId)).thenReturn(Optional.of(ownerUser));

            GameInvitation result =
                    gameInvitationService.sendInvitation(gameId, gameOwnerId, createPrincipal(principalId));

            assertThat(result).isNull();
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void inviteeIsGameEditor_returnsNull() {
            Long gameId = 1L;
            String principalId = "user1";
            String editorId = "editor1";
            String ownerId = "owner1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            when(gameOwnershipResolver.resolve(gameId))
                    .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of(editorId)));
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            PlaygroundUser editorUser = createUser(editorId);
            when(playgroundUserRepository.findById(editorId)).thenReturn(Optional.of(editorUser));

            GameInvitation result =
                    gameInvitationService.sendInvitation(gameId, editorId, createPrincipal(principalId));

            assertThat(result).isNull();
            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void userNotFound_throwsResourceNotFoundException() {
            Long gameId = 1L;
            String ownerId = "owner1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById("nonexistent")).thenReturn(Optional.empty());

            assertThatThrownBy(
                            () -> gameInvitationService.sendInvitation(gameId, "nonexistent", createPrincipal(ownerId)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void blockedByPrincipal_throwsUserBlockedException() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));

            Friendship blockRecord = new Friendship();
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.of(blockRecord));

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(gameId, inviteeId, createPrincipal(ownerId)))
                    .isInstanceOf(UserBlockedException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void blockedByInvitee_throwsUserBlockedException() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));

            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            Friendship blockRecord = new Friendship();
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            inviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.of(blockRecord));

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(gameId, inviteeId, createPrincipal(ownerId)))
                    .isInstanceOf(UserBlockedException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void alreadyParticipant_throwsAlreadyParticipantException() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of(inviteeId));
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            inviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(gameId, inviteeId, createPrincipal(ownerId)))
                    .isInstanceOf(AlreadyParticipantException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void alreadyHasPendingInvitation_throwsAlreadyInvitedException() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            inviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());

            GameInvitation existingPending = createInvitation(5L, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findByGameIdAndInviteeId(gameId, inviteeId))
                    .thenReturn(Optional.of(existingPending));

            assertThatThrownBy(() -> gameInvitationService.sendInvitation(gameId, inviteeId, createPrincipal(ownerId)))
                    .isInstanceOf(AlreadyInvitedException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void reInviteAfterCancelled_reusesExistingRecordResetsToPendingClearsAcceptedDate() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            PlaygroundPrincipal principal = createPrincipal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            inviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());

            GameInvitation existingCancelled = createInvitation(5L, game, inviteeId, GameInvitationStatus.CANCELLED);
            existingCancelled.setAcceptedDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameInvitationRepository.findByGameIdAndInviteeId(gameId, inviteeId))
                    .thenReturn(Optional.of(existingCancelled));

            PlaygroundUser inviterRef = createUser(ownerId);
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(inviterRef);
            when(gameInvitationRepository.save(existingCancelled)).thenReturn(existingCancelled);

            GameInvitation result = gameInvitationService.sendInvitation(gameId, inviteeId, principal);

            assertThat(result).isNotNull();
            assertThat(existingCancelled.getStatus()).isEqualTo(GameInvitationStatus.PENDING);
            assertThat(existingCancelled.getAcceptedDate()).isNull();
            verify(gameInvitationRepository).save(existingCancelled);
            verify(notificationService).createNotification(any(CreateNotificationRequest.class), eq(principal));
        }

        @Test
        void reInviteAfterAccepted_reusesExistingRecordResetsToPending() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String inviteeId = "invitee1";
            PlaygroundPrincipal principal = createPrincipal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());
            when(playgroundUserRepository.findById(inviteeId)).thenReturn(Optional.of(createUser(inviteeId)));
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, inviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            inviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());

            GameInvitation existingAccepted = createInvitation(5L, game, inviteeId, GameInvitationStatus.ACCEPTED);
            existingAccepted.setAcceptedDate(Instant.parse("2025-01-01T00:00:00Z"));
            when(gameInvitationRepository.findByGameIdAndInviteeId(gameId, inviteeId))
                    .thenReturn(Optional.of(existingAccepted));

            PlaygroundUser inviterRef = createUser(ownerId);
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(inviterRef);
            when(gameInvitationRepository.save(existingAccepted)).thenReturn(existingAccepted);

            GameInvitation result = gameInvitationService.sendInvitation(gameId, inviteeId, principal);

            assertThat(result).isNotNull();
            assertThat(existingAccepted.getStatus()).isEqualTo(GameInvitationStatus.PENDING);
            assertThat(existingAccepted.getAcceptedDate()).isNull();
            verify(gameInvitationRepository).save(existingAccepted);
            verify(notificationService).createNotification(any(CreateNotificationRequest.class), eq(principal));
        }
    }

    @Nested
    class SendInvitations {

        @Test
        void bulkWithPartialFailures_someSucceedSomeFailReturnsPerItemResults() {
            Long gameId = 1L;
            String ownerId = "owner1";
            String successInviteeId = "invitee1";
            String failInviteeId = "nonexistent";
            PlaygroundPrincipal principal = createPrincipal(ownerId);
            Game game = createGame(gameId);

            when(gameRepository.findById(gameId)).thenReturn(Optional.of(game));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.SEND_INVITATION);
            when(gameParticipantUserIdResolver.resolveParticipantUserIds(gameId))
                    .thenReturn(Set.of());

            // Success case
            when(playgroundUserRepository.findById(successInviteeId))
                    .thenReturn(Optional.of(createUser(successInviteeId)));
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            ownerId, successInviteeId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            successInviteeId, ownerId, FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(gameInvitationRepository.findByGameIdAndInviteeId(gameId, successInviteeId))
                    .thenReturn(Optional.empty());
            when(playgroundUserRepository.getReferenceById(ownerId)).thenReturn(createUser(ownerId));
            when(playgroundUserRepository.getReferenceById(successInviteeId)).thenReturn(createUser(successInviteeId));
            GameInvitation savedInvitation =
                    createInvitation(10L, game, successInviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.save(any(GameInvitation.class))).thenReturn(savedInvitation);

            // Failure case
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
            when(gameRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() ->
                            gameInvitationService.sendInvitations(999L, List.of("invitee1"), createPrincipal("owner1")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    class AcceptInvitation {

        @Test
        void success_setsStatusToAcceptedAndSetsAcceptedDate() {
            Long invitationId = 10L;
            String inviteeId = "invitee1";
            PlaygroundPrincipal principal = createPrincipal(inviteeId);
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));
            when(gameInvitationRepository.save(invitation)).thenReturn(invitation);

            GameInvitation result = gameInvitationService.acceptInvitation(invitationId, principal);

            assertThat(result.getStatus()).isEqualTo(GameInvitationStatus.ACCEPTED);
            assertThat(result.getAcceptedDate()).isNotNull();
            verify(gameInvitationRepository).save(invitation);
        }

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameInvitationRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.acceptInvitation(999L, createPrincipal("invitee1")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void wrongInvitee_throwsResourceNotFoundException() {
            Long invitationId = 10L;
            String actualInviteeId = "invitee1";
            String wrongUserId = "wronguser";
            Game game = createGame(1L);

            GameInvitation invitation =
                    createInvitation(invitationId, game, actualInviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() -> gameInvitationService.acceptInvitation(invitationId, createPrincipal(wrongUserId)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void notPendingAccepted_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            String inviteeId = "invitee1";
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() -> gameInvitationService.acceptInvitation(invitationId, createPrincipal(inviteeId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).save(any());
        }

        @Test
        void notPendingCancelled_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            String inviteeId = "invitee1";
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.CANCELLED);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() -> gameInvitationService.acceptInvitation(invitationId, createPrincipal(inviteeId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).save(any());
        }
    }

    @Nested
    class DeclineInvitation {

        @Test
        void success_deletesTheInvitationRecord() {
            Long invitationId = 10L;
            String inviteeId = "invitee1";
            Game game = createGame(1L);
            PlaygroundPrincipal principal = createPrincipal(inviteeId);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));

            gameInvitationService.declineInvitation(invitationId, principal);

            verify(gameInvitationRepository).delete(invitation);
        }

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameInvitationRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.declineInvitation(999L, createPrincipal("invitee1")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void wrongInvitee_throwsResourceNotFoundException() {
            Long invitationId = 10L;
            String actualInviteeId = "invitee1";
            String wrongUserId = "wronguser";
            Game game = createGame(1L);

            GameInvitation invitation =
                    createInvitation(invitationId, game, actualInviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(
                            () -> gameInvitationService.declineInvitation(invitationId, createPrincipal(wrongUserId)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(gameInvitationRepository, never()).delete(any());
        }

        @Test
        void notPending_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            String inviteeId = "invitee1";
            Game game = createGame(1L);

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));

            assertThatThrownBy(() -> gameInvitationService.declineInvitation(invitationId, createPrincipal(inviteeId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).delete(any());
        }
    }

    @Nested
    class CancelInvitation {

        @Test
        void success_setsStatusToCancelled() {
            Long invitationId = 10L;
            String ownerId = "owner1";
            Long gameId = 1L;
            PlaygroundPrincipal principal = createPrincipal(ownerId);
            Game game = createGame(gameId);
            String inviteeId = "invitee1";

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.PENDING);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL_INVITATION);
            when(gameInvitationRepository.save(invitation)).thenReturn(invitation);

            GameInvitation result = gameInvitationService.cancelInvitation(invitationId, principal);

            assertThat(result.getStatus()).isEqualTo(GameInvitationStatus.CANCELLED);
            verify(gameInvitationRepository).save(invitation);
        }

        @Test
        void notFound_throwsResourceNotFoundException() {
            when(gameInvitationRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> gameInvitationService.cancelInvitation(999L, createPrincipal("owner1")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        void notPending_throwsInvalidInvitationStatusException() {
            Long invitationId = 10L;
            String ownerId = "owner1";
            Long gameId = 1L;
            Game game = createGame(gameId);
            String inviteeId = "invitee1";

            GameInvitation invitation = createInvitation(invitationId, game, inviteeId, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findById(invitationId)).thenReturn(Optional.of(invitation));
            stubOwnershipResolve(gameId, ownerId);
            stubPermissionAllowed(PlaygroundResourceAction.CANCEL_INVITATION);

            assertThatThrownBy(() -> gameInvitationService.cancelInvitation(invitationId, createPrincipal(ownerId)))
                    .isInstanceOf(InvalidInvitationStatusException.class);

            verify(gameInvitationRepository, never()).save(any());
        }
    }

    @Nested
    class GetGameInvitations {

        @Test
        void withStatusFilter_delegatesToFindByGameIdAndStatus() {
            Long gameId = 1L;
            GameInvitationStatus status = GameInvitationStatus.PENDING;
            Scrollable scrollable = Scrollable.ofSize(10);
            Window<GameInvitation> expectedWindow = Window.from(List.of(), p -> ScrollPosition.offset());

            when(gameInvitationRepository.findByGameIdAndStatus(
                            gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(expectedWindow);

            Window<GameInvitation> result = gameInvitationService.getGameInvitations(gameId, status, scrollable);

            assertThat(result).isEqualTo(expectedWindow);
            verify(gameInvitationRepository)
                    .findByGameIdAndStatus(
                            gameId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
            verify(gameInvitationRepository, never()).findByGameId(any(), any(), any(), any());
        }

        @Test
        void withoutStatusFilter_delegatesToFindByGameId() {
            Long gameId = 1L;
            Scrollable scrollable = Scrollable.ofSize(10);
            Window<GameInvitation> expectedWindow = Window.from(List.of(), p -> ScrollPosition.offset());

            when(gameInvitationRepository.findByGameId(
                            gameId, scrollable.position(), scrollable.limit(), scrollable.sort()))
                    .thenReturn(expectedWindow);

            Window<GameInvitation> result = gameInvitationService.getGameInvitations(gameId, null, scrollable);

            assertThat(result).isEqualTo(expectedWindow);
            verify(gameInvitationRepository)
                    .findByGameId(gameId, scrollable.position(), scrollable.limit(), scrollable.sort());
            verify(gameInvitationRepository, never()).findByGameIdAndStatus(any(), any(), any(), any(), any());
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
                    .findByGameIdInAndInviteeIdAndStatusIn(any(), any(), any(), any(), any(), any());
        }

        @Test
        void emptyGameIds_returnsEmptyMap() {
            Map<Long, GameInvitation> result = gameInvitationService.getViewerInvitationsByGameIds(Set.of(), "user1");

            assertThat(result).isEmpty();
            verify(gameInvitationRepository, never())
                    .findByGameIdInAndInviteeIdAndStatusIn(any(), any(), any(), any(), any(), any());
        }

        @Test
        void prioritizesPendingOverAcceptedWhenBothExistForSameGame() {
            Long gameId = 1L;
            String userId = "user1";
            Game game = createGame(gameId);

            GameInvitation pendingInvitation = createInvitation(10L, game, userId, GameInvitationStatus.PENDING);
            GameInvitation acceptedInvitation = createInvitation(11L, game, userId, GameInvitationStatus.ACCEPTED);

            List<GameInvitationStatus> statuses = List.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED);
            when(gameInvitationRepository.findByGameIdInAndInviteeIdAndStatusIn(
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
                    createInvitation(1L, game, "user1", GameInvitationStatus.PENDING),
                    createInvitation(2L, game, "user2", GameInvitationStatus.ACCEPTED));

            when(gameInvitationRepository.findAllById(ids)).thenReturn(expectedInvitations);

            List<GameInvitation> result = gameInvitationService.getInvitationsByIds(ids);

            assertThat(result).isEqualTo(expectedInvitations);
            verify(gameInvitationRepository).findAllById(ids);
        }
    }

    private PlaygroundPrincipal createPrincipal(String userId) {
        return new PlaygroundPrincipal(
                userId,
                "testuser",
                "test@example.com",
                "Test",
                "User",
                "Test User",
                Set.of(new SimpleGrantedAuthority("ROLE-user")),
                Locale.US);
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

    private GameInvitation createInvitation(Long id, Game game, String inviteeId, GameInvitationStatus status) {
        PlaygroundUser invitee = createUser(inviteeId);
        GameInvitation invitation = new GameInvitation();
        invitation.setId(id);
        invitation.setGame(game);
        invitation.setInvitee(invitee);
        invitation.setStatus(status);
        return invitation;
    }

    private PlaygroundUser createUser(String userId) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(userId);
        return user;
    }

    private void stubOwnershipResolve(Long gameId, String ownerId) {
        when(gameOwnershipResolver.resolve(gameId))
                .thenReturn(new GameOwnershipResolver.GameOwnership(ownerId, List.of()));
    }

    private void stubPermissionAllowed(PlaygroundResourceAction action) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(action, true));
    }
}
