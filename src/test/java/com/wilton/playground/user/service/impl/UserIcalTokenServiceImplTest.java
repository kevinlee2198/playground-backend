package com.wilton.playground.user.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.user.repository.UserIcalTokenRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class UserIcalTokenServiceImplTest {

    private static final Long USER_ID = 7L;

    @Mock
    private UserIcalTokenRepository userIcalTokenRepository;

    private UserIcalTokenServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new UserIcalTokenServiceImpl(userIcalTokenRepository);
    }

    @Nested
    class GetOrCreateIcalToken {

        @Test
        void insertsGeneratedTokenOf64LowercaseHexChars() {
            when(userIcalTokenRepository.insertIfAbsent(eq(USER_ID), anyString()))
                    .thenReturn(1);
            when(userIcalTokenRepository.findTokenByUserId(USER_ID)).thenReturn(Optional.of("stored"));

            String result = service.getOrCreateIcalToken(USER_ID);

            ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
            verify(userIcalTokenRepository).insertIfAbsent(eq(USER_ID), token.capture());
            assertThat(token.getValue()).matches("[0-9a-f]{64}");
            assertThat(result).isEqualTo("stored");
        }

        @Test
        void raceLoser_returnsWinnersToken() {
            when(userIcalTokenRepository.insertIfAbsent(eq(USER_ID), anyString()))
                    .thenReturn(0);
            when(userIcalTokenRepository.findTokenByUserId(USER_ID)).thenReturn(Optional.of("winner"));

            assertThat(service.getOrCreateIcalToken(USER_ID)).isEqualTo("winner");
        }
    }

    @Nested
    class FindIcalToken {

        @Test
        void existingToken_returnsItWithoutWriting() {
            when(userIcalTokenRepository.findTokenByUserId(USER_ID)).thenReturn(Optional.of("stored"));

            assertThat(service.findIcalToken(USER_ID)).contains("stored");
            verify(userIcalTokenRepository, never()).insertIfAbsent(any(), any());
            verify(userIcalTokenRepository, never()).upsert(any(), any());
        }

        @Test
        void noToken_returnsEmptyWithoutCreating() {
            when(userIcalTokenRepository.findTokenByUserId(USER_ID)).thenReturn(Optional.empty());

            assertThat(service.findIcalToken(USER_ID)).isEmpty();
            verify(userIcalTokenRepository, never()).insertIfAbsent(any(), any());
        }
    }

    @Nested
    class RotateIcalToken {

        @Test
        void upsertsAndReturnsFreshToken() {
            String first = service.rotateIcalToken(USER_ID);
            String second = service.rotateIcalToken(USER_ID);

            assertThat(first).matches("[0-9a-f]{64}");
            assertThat(second).matches("[0-9a-f]{64}").isNotEqualTo(first);
            verify(userIcalTokenRepository).upsert(USER_ID, first);
            verify(userIcalTokenRepository).upsert(USER_ID, second);
        }
    }
}
