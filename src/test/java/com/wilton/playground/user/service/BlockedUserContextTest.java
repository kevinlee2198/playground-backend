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

import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.domain.UserBlock;
import com.wilton.playground.user.repository.UserBlockRepository;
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
    private UserBlockRepository userBlockRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        blockedUserContext = new BlockedUserContext(PRINCIPAL_ID, userBlockRepository);
    }

    private UserBlock userBlock(String blockerId, String blockedId) {
        PlaygroundUser blocker = new PlaygroundUser();
        blocker.setId(blockerId);
        PlaygroundUser blocked = new PlaygroundUser();
        blocked.setId(blockedId);

        UserBlock block = new UserBlock();
        block.setBlocker(blocker);
        block.setBlocked(blocked);
        return block;
    }

    private void mockSingleWindow(List<UserBlock> blocks) {
        Window<UserBlock> window = Window.from(blocks, ScrollPosition::offset, false);
        when(userBlockRepository.findByBlockerIdOrBlockedId(
                        eq(PRINCIPAL_ID),
                        eq(PRINCIPAL_ID),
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
        void returnBlockedUserIdWhenPrincipalIsBlocker() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, "blocked-user-1")));

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocked-user-1"), result);
        }

        @Test
        void returnBlockedUserIdWhenPrincipalIsBlocked() {
            mockSingleWindow(List.of(userBlock("blocker-user-1", PRINCIPAL_ID)));

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocker-user-1"), result);
        }

        @Test
        void returnsBothDirections() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, "blocked-by-me"), userBlock("blocked-me", PRINCIPAL_ID)));

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocked-by-me", "blocked-me"), result);
        }

        @Test
        void lazilyLoadsOnlyOnce() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, "blocked-user-1")));

            blockedUserContext.getBlockedUserIds();
            blockedUserContext.getBlockedUserIds();

            verify(userBlockRepository, times(1)).findByBlockerIdOrBlockedId(any(), any(), any(), any(), any());
        }

        @Test
        void aggregatesResultsAcrossMultiplePages() {
            UserBlock page1Block = userBlock(PRINCIPAL_ID, "blocked-user-1");
            UserBlock page2Block = userBlock(PRINCIPAL_ID, "blocked-user-2");

            Window<UserBlock> firstWindow = Window.from(List.of(page1Block), ScrollPosition::offset, true);
            Window<UserBlock> secondWindow = Window.from(List.of(page2Block), ScrollPosition::offset, false);

            when(userBlockRepository.findByBlockerIdOrBlockedId(
                            eq(PRINCIPAL_ID),
                            eq(PRINCIPAL_ID),
                            any(ScrollPosition.class),
                            any(Limit.class),
                            any(Sort.class)))
                    .thenReturn(firstWindow)
                    .thenReturn(secondWindow);

            Set<String> result = blockedUserContext.getBlockedUserIds();

            assertEquals(Set.of("blocked-user-1", "blocked-user-2"), result);
            verify(userBlockRepository, times(2)).findByBlockerIdOrBlockedId(any(), any(), any(), any(), any());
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
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, "blocked-user-1")));

            assertTrue(blockedUserContext.isBlocked("blocked-user-1"));
        }

        @Test
        void returnsFalseForNonBlockedUser() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, "blocked-user-1")));

            assertFalse(blockedUserContext.isBlocked("other-user"));
        }
    }
}
