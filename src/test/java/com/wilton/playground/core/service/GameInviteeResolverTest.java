package com.wilton.playground.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.core.GameInvitationStatus;
import com.wilton.playground.core.repository.GameInvitationRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameInviteeResolverTest {

    private GameInviteeResolver resolver;

    @Mock
    private GameInvitationRepository gameInvitationRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        resolver = new GameInviteeResolver(gameInvitationRepository);
    }

    @Nested
    class Resolve {

        @Test
        void returnsBothPendingAndAcceptedInviteeIds() {
            when(gameInvitationRepository.findInviteeIdsByGameIdAndStatus(1L, GameInvitationStatus.PENDING))
                    .thenReturn(List.of("user-a", "user-b"));
            when(gameInvitationRepository.findInviteeIdsByGameIdAndStatus(1L, GameInvitationStatus.ACCEPTED))
                    .thenReturn(List.of("user-c"));

            GameInviteeResolver.GameInvitees result = resolver.resolve(1L);

            assertThat(result.pendingInviteeIds()).containsExactly("user-a", "user-b");
            assertThat(result.acceptedInviteeIds()).containsExactly("user-c");
        }

        @Test
        void returnsEmptyListsWhenNoInvitationsExist() {
            when(gameInvitationRepository.findInviteeIdsByGameIdAndStatus(1L, GameInvitationStatus.PENDING))
                    .thenReturn(List.of());
            when(gameInvitationRepository.findInviteeIdsByGameIdAndStatus(1L, GameInvitationStatus.ACCEPTED))
                    .thenReturn(List.of());

            GameInviteeResolver.GameInvitees result = resolver.resolve(1L);

            assertThat(result.pendingInviteeIds()).isEmpty();
            assertThat(result.acceptedInviteeIds()).isEmpty();
        }

        @Test
        void delegatesToRepositoryWithCorrectStatusParameters() {
            when(gameInvitationRepository.findInviteeIdsByGameIdAndStatus(42L, GameInvitationStatus.PENDING))
                    .thenReturn(List.of());
            when(gameInvitationRepository.findInviteeIdsByGameIdAndStatus(42L, GameInvitationStatus.ACCEPTED))
                    .thenReturn(List.of());

            resolver.resolve(42L);

            verify(gameInvitationRepository).findInviteeIdsByGameIdAndStatus(42L, GameInvitationStatus.PENDING);
            verify(gameInvitationRepository).findInviteeIdsByGameIdAndStatus(42L, GameInvitationStatus.ACCEPTED);
        }
    }
}
