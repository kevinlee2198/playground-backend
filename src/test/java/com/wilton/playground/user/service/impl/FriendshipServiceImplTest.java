package com.wilton.playground.user.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.user.PlaygroundPrincipal;
import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.exception.InvalidFriendshipStateException;
import com.wilton.playground.user.exception.SelfActionException;
import com.wilton.playground.user.repository.FriendshipRepository;
import com.wilton.playground.user.service.FriendshipService;
import com.wilton.playground.user.service.PlaygroundUserService;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class FriendshipServiceImplTest {

    private FriendshipService friendshipService;

    @Mock
    private FriendshipRepository friendshipRepository;

    @Mock
    private PlaygroundUserService playgroundUserService;

    @Mock
    private NotificationPublisher notificationPublisher;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        friendshipService =
                new FriendshipServiceImpl(friendshipRepository, playgroundUserService, notificationPublisher);
    }

    // -------------------------------------------------------------------------
    // cancelFriendRequest
    // -------------------------------------------------------------------------

    @Nested
    class CancelFriendRequest {

        @Test
        void cancelsPendingRequest_deletesRow_returnsDeletedFriendship() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship pending = createFriendship("user-a", "user-b", FriendshipStatus.PENDING);

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.of(pending));

            Friendship result = friendshipService.cancelFriendRequest("user-b", principal);

            assertNotNull(result);
            assertEquals(FriendshipStatus.PENDING, result.getFriendshipStatus());
            verify(friendshipRepository).delete(pending);
        }

        @Test
        void noPendingRequest_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.empty());

            assertThrows(
                    ResourceNotFoundException.class, () -> friendshipService.cancelFriendRequest("user-b", principal));

            verify(friendshipRepository, never()).delete(any(Friendship.class));
        }

        @Test
        void requestExistsButNotPending_throwsInvalidFriendshipStateException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship accepted = createFriendship("user-a", "user-b", FriendshipStatus.ACCEPTED);

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.of(accepted));

            assertThrows(
                    InvalidFriendshipStateException.class,
                    () -> friendshipService.cancelFriendRequest("user-b", principal));

            verify(friendshipRepository, never()).delete(any(Friendship.class));
        }
    }

    // -------------------------------------------------------------------------
    // blockUser
    // -------------------------------------------------------------------------

    @Nested
    class BlockUser {

        @Test
        void blocksUserWithNoExistingRelationship_createsBlockedRecord() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            PlaygroundUser requester = new PlaygroundUser();
            requester.setId("user-a");
            PlaygroundUser addressee = new PlaygroundUser();
            addressee.setId("user-b");

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-b", "user-a"))
                    .thenReturn(Optional.empty());
            when(playgroundUserService.getUserStrict(eq("user-a"), any(PlaygroundPrincipal.class)))
                    .thenReturn(requester);
            when(playgroundUserService.getUserStrict(eq("user-b"), any(PlaygroundPrincipal.class)))
                    .thenReturn(addressee);

            Friendship saved = createFriendship("user-a", "user-b", FriendshipStatus.BLOCKED);
            when(friendshipRepository.save(any(Friendship.class))).thenReturn(saved);

            Friendship result = friendshipService.blockUser("user-b", principal);

            assertEquals(FriendshipStatus.BLOCKED, result.getFriendshipStatus());
            verify(friendshipRepository).save(any(Friendship.class));
        }

        @Test
        void blocksUserWhoAlreadyBlockedCaller_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship incomingBlock = createFriendship("user-b", "user-a", FriendshipStatus.BLOCKED);

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-b", "user-a"))
                    .thenReturn(Optional.of(incomingBlock));

            assertThrows(AccessDeniedException.class, () -> friendshipService.blockUser("user-b", principal));
        }

        @Test
        void blockSelf_throwsSelfActionException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            assertThrows(SelfActionException.class, () -> friendshipService.blockUser("user-a", principal));

            verify(friendshipRepository, never()).save(any(Friendship.class));
        }

        @Test
        void blocksExistingFriend_updatesStatusToBlocked() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship accepted = createFriendship("user-a", "user-b", FriendshipStatus.ACCEPTED);

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.of(accepted));
            when(friendshipRepository.save(accepted)).thenReturn(accepted);

            Friendship result = friendshipService.blockUser("user-b", principal);

            assertEquals(FriendshipStatus.BLOCKED, result.getFriendshipStatus());
            verify(friendshipRepository).save(accepted);
        }
    }

    // -------------------------------------------------------------------------
    // unblockUser
    // -------------------------------------------------------------------------

    @Nested
    class UnblockUser {

        @Test
        void unblocksUserPrincipalBlocked_deletesRow_returnsDeletedFriendship() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship blocked = createFriendship("user-a", "user-b", FriendshipStatus.BLOCKED);

            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            "user-a", "user-b", FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.of(blocked));

            Optional<Friendship> result = friendshipService.unblockUser("user-b", principal);

            assertTrue(result.isPresent());
            assertEquals(FriendshipStatus.BLOCKED, result.get().getFriendshipStatus());
            verify(friendshipRepository).delete(blocked);
        }

        @Test
        void noBlockRecordInEitherDirection_throwsResourceNotFoundException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");

            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            "user-a", "user-b", FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            "user-b", "user-a", FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());

            assertThrows(ResourceNotFoundException.class, () -> friendshipService.unblockUser("user-b", principal));

            verify(friendshipRepository, never()).delete(any(Friendship.class));
        }

        @Test
        void callerIsBlockedByOtherUser_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship incomingBlock = createFriendship("user-b", "user-a", FriendshipStatus.BLOCKED);

            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            "user-a", "user-b", FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.empty());
            when(friendshipRepository.findByRequesterIdAndAddresseeIdAndFriendshipStatus(
                            "user-b", "user-a", FriendshipStatus.BLOCKED))
                    .thenReturn(Optional.of(incomingBlock));

            assertThrows(AccessDeniedException.class, () -> friendshipService.unblockUser("user-b", principal));

            verify(friendshipRepository, never()).delete(any(Friendship.class));
        }
    }

    // -------------------------------------------------------------------------
    // acceptFriendRequest - principal validation
    // -------------------------------------------------------------------------

    @Nested
    class AcceptFriendRequest {

        @Test
        void principalIsNotAddressee_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            // The friendship has addressee = "user-c", not the principal "user-b"
            Friendship pending = createFriendship("user-a", "user-c", FriendshipStatus.PENDING);

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.of(pending));

            assertThrows(AccessDeniedException.class, () -> friendshipService.acceptFriendRequest("user-a", principal));
        }
    }

    // -------------------------------------------------------------------------
    // declineFriendRequest - principal validation
    // -------------------------------------------------------------------------

    @Nested
    class DeclineFriendRequest {

        @Test
        void principalIsNotAddressee_throwsAccessDeniedException() {
            PlaygroundPrincipal principal = createPrincipal("user-b");
            // The friendship has addressee = "user-c", not the principal "user-b"
            Friendship pending = createFriendship("user-a", "user-c", FriendshipStatus.PENDING);

            when(friendshipRepository.findByRequesterIdAndAddresseeId("user-a", "user-b"))
                    .thenReturn(Optional.of(pending));

            assertThrows(
                    AccessDeniedException.class, () -> friendshipService.declineFriendRequest("user-a", principal));
        }
    }

    // -------------------------------------------------------------------------
    // isEitherUserBlocked
    // -------------------------------------------------------------------------

    @Nested
    class IsEitherUserBlocked {

        @Test
        void blockRecordExistsWithUser1AsRequester_returnsTrue() {
            Friendship blocked = createFriendship("user-a", "user-b", FriendshipStatus.BLOCKED);

            when(friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(Optional.of(blocked));

            assertTrue(friendshipService.isEitherUserBlocked("user-a", "user-b"));
        }

        @Test
        void blockRecordExistsWithUser2AsRequester_returnsTrue() {
            Friendship blocked = createFriendship("user-b", "user-a", FriendshipStatus.BLOCKED);

            when(friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(Optional.of(blocked));

            assertTrue(friendshipService.isEitherUserBlocked("user-a", "user-b"));
        }

        @Test
        void noRecordExists_returnsFalse() {
            when(friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(Optional.empty());

            assertFalse(friendshipService.isEitherUserBlocked("user-a", "user-b"));
        }

        @Test
        void acceptedFriendshipExists_returnsFalse() {
            Friendship accepted = createFriendship("user-a", "user-b", FriendshipStatus.ACCEPTED);

            when(friendshipRepository.findByRequesterIdAndAddresseeIdOrRequesterIdAndAddresseeId(
                            "user-a", "user-b", "user-b", "user-a"))
                    .thenReturn(Optional.of(accepted));

            assertFalse(friendshipService.isEitherUserBlocked("user-a", "user-b"));
        }
    }

    // -------------------------------------------------------------------------
    // getFriendships (batch mapping variant)
    // -------------------------------------------------------------------------

    @Nested
    class GetFriendshipsForUsers {

        @Test
        void excludesBlockedFriendships() {
            PlaygroundPrincipal principal = createPrincipal("user-a");
            Friendship accepted = createFriendship("user-a", "user-b", FriendshipStatus.ACCEPTED);

            Window<Friendship> window = Window.from(List.of(accepted), i -> ScrollPosition.offset(), false);

            when(friendshipRepository
                            .findByRequesterIdAndAddresseeIdInAndFriendshipStatusNotOrAddresseeIdAndRequesterIdInAndFriendshipStatusNot(
                                    eq("user-a"),
                                    eq(Set.of("user-b", "user-c")),
                                    eq(FriendshipStatus.BLOCKED),
                                    eq("user-a"),
                                    eq(Set.of("user-b", "user-c")),
                                    eq(FriendshipStatus.BLOCKED),
                                    any(),
                                    any(),
                                    any()))
                    .thenReturn(window);

            Scrollable scrollable = new Scrollable(ScrollPosition.offset(), Limit.of(20), Sort.by("id"));

            Window<Friendship> result =
                    friendshipService.getFriendships(Set.of("user-b", "user-c"), scrollable, principal);

            assertEquals(1, result.getContent().size());
            assertEquals(FriendshipStatus.ACCEPTED, result.getContent().get(0).getFriendshipStatus());
        }
    }

    // -------------------------------------------------------------------------
    // Helper methods
    // -------------------------------------------------------------------------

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

    private Friendship createFriendship(String requesterId, String addresseeId, FriendshipStatus status) {
        PlaygroundUser requester = new PlaygroundUser();
        requester.setId(requesterId);
        PlaygroundUser addressee = new PlaygroundUser();
        addressee.setId(addresseeId);

        Friendship friendship = new Friendship();
        friendship.setRequester(requester);
        friendship.setAddressee(addressee);
        friendship.setFriendshipStatus(status);
        return friendship;
    }
}
