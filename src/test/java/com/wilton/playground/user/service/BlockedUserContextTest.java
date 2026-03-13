package com.wilton.playground.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.user.domain.Friendship;
import com.wilton.playground.user.domain.FriendshipStatus;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.FriendshipRepository;
import java.util.List;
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

class BlockedUserContextTest {

    private static final String PRINCIPAL_ID = "principal-1";

    private BlockedUserContext blockedUserContext;

    @Mock
    private FriendshipRepository friendshipRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        blockedUserContext = new BlockedUserContext(PRINCIPAL_ID, friendshipRepository);
    }

    private Friendship friendship(String requesterId, String addresseeId) {
        PlaygroundUser requester = new PlaygroundUser();
        requester.setId(requesterId);
        PlaygroundUser addressee = new PlaygroundUser();
        addressee.setId(addresseeId);

        Friendship f = new Friendship();
        f.setRequester(requester);
        f.setAddressee(addressee);
        f.setFriendshipStatus(FriendshipStatus.BLOCKED);
        return f;
    }

    private void mockSingleWindow(List<Friendship> friendships) {
        Window<Friendship> window = Window.from(friendships, ScrollPosition::offset, false);
        when(friendshipRepository.findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                        eq(PRINCIPAL_ID),
                        eq(FriendshipStatus.BLOCKED),
                        eq(PRINCIPAL_ID),
                        eq(FriendshipStatus.BLOCKED),
                        any(ScrollPosition.class),
                        any(Limit.class),
                        any(Sort.class)))
                .thenReturn(window);
    }

    @Nested
    class GetBlockedUserIds {

        @Test
        void returnsEmptySetWhenNoBlockedUsers() {
            mockSingleWindow(List.of());

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertTrue(result.isEmpty());
        }

        @Test
        void returnBlockedUserIdWhenPrincipalIsRequester() {
            mockSingleWindow(List.of(friendship(PRINCIPAL_ID, "blocked-user-1")));

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocked-user-1"), result);
        }

        @Test
        void returnBlockedUserIdWhenPrincipalIsAddressee() {
            mockSingleWindow(List.of(friendship("blocker-user-1", PRINCIPAL_ID)));

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocker-user-1"), result);
        }

        @Test
        void returnsBothDirections() {
            mockSingleWindow(
                    List.of(friendship(PRINCIPAL_ID, "blocked-by-me"), friendship("blocked-me", PRINCIPAL_ID)));

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocked-by-me", "blocked-me"), result);
        }

        @Test
        void lazilyLoadsOnlyOnce() {
            mockSingleWindow(List.of(friendship(PRINCIPAL_ID, "blocked-user-1")));

            blockedUserContext.getBlockedUserIds();
            blockedUserContext.getBlockedUserIds();

            verify(friendshipRepository, times(1))
                    .findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            any(), any(), any(), any(), any(), any(), any());
        }

        @Test
        void aggregatesResultsAcrossMultiplePages() {
            Friendship page1Friendship = friendship(PRINCIPAL_ID, "blocked-user-1");
            Friendship page2Friendship = friendship(PRINCIPAL_ID, "blocked-user-2");

            Window<Friendship> firstWindow = Window.from(List.of(page1Friendship), ScrollPosition::offset, true);
            Window<Friendship> secondWindow = Window.from(List.of(page2Friendship), ScrollPosition::offset, false);

            when(friendshipRepository.findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            eq(PRINCIPAL_ID),
                            eq(FriendshipStatus.BLOCKED),
                            eq(PRINCIPAL_ID),
                            eq(FriendshipStatus.BLOCKED),
                            any(ScrollPosition.class),
                            any(Limit.class),
                            any(Sort.class)))
                    .thenReturn(firstWindow)
                    .thenReturn(secondWindow);

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocked-user-1", "blocked-user-2"), result);
            verify(friendshipRepository, times(2))
                    .findByRequesterIdAndFriendshipStatusOrAddresseeIdAndFriendshipStatus(
                            any(), any(), any(), any(), any(), any(), any());
        }
    }

    @Nested
    class Empty {

        @Test
        void returnsEmptyBlockedIds() {
            assertTrue(BlockedUserContext.empty().getBlockedUserIds().isEmpty());
        }

        @Test
        void isNotBlocked() {
            assertFalse(BlockedUserContext.empty().isBlocked("any-user"));
        }
    }

    @Nested
    class OrEmpty {

        @Test
        void returnsContextWhenNonNull() {
            assertSame(blockedUserContext, BlockedUserContext.orEmpty(blockedUserContext));
        }

        @Test
        void returnsEmptyWhenNull() {
            BlockedUserContext result = BlockedUserContext.orEmpty(null);
            assertTrue(result.getBlockedUserIds().isEmpty());
        }
    }

    @Nested
    class IsBlocked {

        @Test
        void returnsTrueForBlockedUser() {
            mockSingleWindow(List.of(friendship(PRINCIPAL_ID, "blocked-user-1")));

            assertTrue(blockedUserContext.isBlocked("blocked-user-1"));
        }

        @Test
        void returnsFalseForNonBlockedUser() {
            mockSingleWindow(List.of(friendship(PRINCIPAL_ID, "blocked-user-1")));

            assertFalse(blockedUserContext.isBlocked("other-user"));
        }
    }
}
