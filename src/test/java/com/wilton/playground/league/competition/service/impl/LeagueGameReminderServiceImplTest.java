package com.wilton.playground.league.competition.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.league.competition.repository.GameReminderSentRepository;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.time.Duration;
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

class LeagueGameReminderServiceImplTest {

    private static final Long GAME_ID = 200L;
    private static final Instant START = Instant.parse("2026-06-06T17:00:00Z");
    private static final Instant NOW = START.minus(Duration.ofMinutes(110));

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameReminderSentRepository sentRepository;

    @Mock
    private NotificationRecipients recipients;

    @Mock
    private NotificationPublisher notificationPublisher;

    private LeagueGameReminderServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new LeagueGameReminderServiceImpl(
                gameRepository, gameWriteGate, sentRepository, recipients, notificationPublisher);
        when(sentRepository.claim(GAME_ID)).thenReturn(1);
        when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(1L, 2L));
    }

    @Nested
    class FindDueGameIds {

        @Test
        void queriesScheduledLeagueGamesStartingWithinTwoHours() {
            when(gameRepository.findByLeagueIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                            GameStatus.SCHEDULED, NOW, NOW.plus(Duration.ofHours(2))))
                    .thenReturn(List.of(game(GameStatus.SCHEDULED, START)));

            assertThat(service.findDueGameIds(NOW)).containsExactly(GAME_ID);
        }
    }

    @Nested
    class Remind {

        @Test
        void dueGame_claimsAndRemindsBothRosters() {
            stored(game(GameStatus.SCHEDULED, START));

            assertThat(service.remind(GAME_ID, NOW)).isTrue();

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<CreateNotificationRequest>> captor = ArgumentCaptor.forClass(List.class);
            verify(notificationPublisher).publish(captor.capture());
            assertThat(captor.getValue())
                    .allSatisfy(request -> {
                        assertThat(request.causeId()).isNotNull();
                        assertThat(request.template()).isEqualTo(NotificationTemplate.GAME_REMINDER);
                        assertThat(request.tokenMap()).isEqualTo(Map.of("gameId", GAME_ID));
                    })
                    .extracting(CreateNotificationRequest::recipientId)
                    .containsExactlyInAnyOrder(1L, 2L);
        }

        @Test
        void alreadyClaimed_sendsNothing() {
            stored(game(GameStatus.SCHEDULED, START));
            when(sentRepository.claim(GAME_ID)).thenReturn(0);

            assertThat(service.remind(GAME_ID, NOW)).isFalse();
            verify(notificationPublisher, never()).publish(anyList());
        }

        @Test
        void cancelledOrRescheduledOutOfTheWindow_isNotClaimed() {
            stored(game(GameStatus.CANCELLED, START));
            assertThat(service.remind(GAME_ID, NOW)).isFalse();

            stored(game(GameStatus.SCHEDULED, START.plus(Duration.ofDays(1))));
            assertThat(service.remind(GAME_ID, NOW)).isFalse();

            verify(sentRepository, never()).claim(any());
        }

        @Test
        void emptyRosters_stillClaim_butPublishNothing() {
            stored(game(GameStatus.SCHEDULED, START));
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of());

            assertThat(service.remind(GAME_ID, NOW)).isTrue();
            verify(sentRepository).claim(GAME_ID);
            verify(notificationPublisher, never()).publish(anyList());
        }
    }

    private void stored(Game game) {
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(game)));
    }

    private static Game game(GameStatus status, Instant startDate) {
        Game g = new Game();
        g.setId(GAME_ID);
        g.setLeagueId(10L);
        g.setGameStatus(status);
        g.setStartDate(startDate);
        return g;
    }
}
