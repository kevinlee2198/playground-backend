package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.BlockedUserContext;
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

    private static final Long PRINCIPAL_ID = 1L;

    private BlockedUserContext blockedUserContext;

    @Mock
    private UserBlockRepository userBlockRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        blockedUserContext = new BlockedUserContextImpl(PRINCIPAL_ID, userBlockRepository);
    }

    private UserBlock userBlock(Long blockerId, Long blockedId) {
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
        when(userBlockRepository.findByBlocker_IdOrBlocked_Id(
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

            Set<Long> result = blockedUserContext.getBlockedUserIds();

            assertThat(result).isEmpty();
        }

        @Test
        void returnBlockedUserIdWhenPrincipalIsBlocker() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, 10L)));

            Set<Long> result = blockedUserContext.getBlockedUserIds();

            assertThat(result).containsExactly(10L);
        }

        @Test
        void returnBlockedUserIdWhenPrincipalIsBlocked() {
            mockSingleWindow(List.of(userBlock(20L, PRINCIPAL_ID)));

            Set<Long> result = blockedUserContext.getBlockedUserIds();

            assertThat(result).containsExactly(20L);
        }

        @Test
        void returnsBothDirections() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, 10L), userBlock(20L, PRINCIPAL_ID)));

            Set<Long> result = blockedUserContext.getBlockedUserIds();

            assertThat(result).containsExactlyInAnyOrder(10L, 20L);
        }

        @Test
        void lazilyLoadsOnlyOnce() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, 10L)));

            blockedUserContext.getBlockedUserIds();
            blockedUserContext.getBlockedUserIds();

            verify(userBlockRepository, times(1)).findByBlocker_IdOrBlocked_Id(any(), any(), any(), any(), any());
        }

        @Test
        void aggregatesResultsAcrossMultiplePages() {
            UserBlock page1Block = userBlock(PRINCIPAL_ID, 10L);
            UserBlock page2Block = userBlock(PRINCIPAL_ID, 11L);

            Window<UserBlock> firstWindow = Window.from(List.of(page1Block), ScrollPosition::offset, true);
            Window<UserBlock> secondWindow = Window.from(List.of(page2Block), ScrollPosition::offset, false);

            when(userBlockRepository.findByBlocker_IdOrBlocked_Id(
                            eq(PRINCIPAL_ID),
                            eq(PRINCIPAL_ID),
                            any(ScrollPosition.class),
                            any(Limit.class),
                            any(Sort.class)))
                    .thenReturn(firstWindow)
                    .thenReturn(secondWindow);

            Set<Long> result = blockedUserContext.getBlockedUserIds();

            assertThat(result).containsExactlyInAnyOrder(10L, 11L);
            verify(userBlockRepository, times(2)).findByBlocker_IdOrBlocked_Id(any(), any(), any(), any(), any());
        }
    }

    @Nested
    class Empty {

        @Test
        void returnsEmptyBlockedIds() {
            assertThat(BlockedUserContext.empty().getBlockedUserIds()).isEmpty();
        }

        @Test
        void isNotBlocked() {
            assertThat(BlockedUserContext.empty().isBlocked(99L)).isFalse();
        }
    }

    @Nested
    class OrEmpty {

        @Test
        void returnsContextWhenNonNull() {
            assertThat(BlockedUserContext.orEmpty(blockedUserContext)).isSameAs(blockedUserContext);
        }

        @Test
        void returnsEmptyWhenNull() {
            BlockedUserContext result = BlockedUserContext.orEmpty(null);
            assertThat(result.getBlockedUserIds()).isEmpty();
        }
    }

    @Nested
    class IsBlocked {

        @Test
        void returnsTrueForBlockedUser() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, 10L)));

            assertThat(blockedUserContext.isBlocked(10L)).isTrue();
        }

        @Test
        void returnsFalseForNonBlockedUser() {
            mockSingleWindow(List.of(userBlock(PRINCIPAL_ID, 10L)));

            assertThat(blockedUserContext.isBlocked(99L)).isFalse();
        }
    }
}
