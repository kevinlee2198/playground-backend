package com.wilton.playground.league.casual.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceNotificationSentRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.rrule.WeeklyRruleExpander;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Materialized;
import com.wilton.playground.league.casual.service.dto.OccurrenceNotificationUnit.Unmaterialized;
import com.wilton.playground.league.exception.RRuleInvalidException;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

class OccurrenceNotificationServiceImplTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final Long GAME_ID = 900L;
    private static final LocalDateTime DTSTART = LocalDateTime.parse("2026-04-21T19:00");

    private static final LocalDate DATE = LocalDate.of(2026, 5, 5);
    private static final Instant START = Instant.parse("2026-05-05T23:00:00Z");
    private static final Instant REMINDER_NOW = START.minus(Duration.ofHours(1));
    private static final Instant UPCOMING_NOW = START.minus(Duration.ofHours(20));

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private OccurrenceRsvpRepository occurrenceRsvpRepository;

    @Mock
    private OccurrenceNotificationSentRepository sentRepository;

    @Mock
    private NotificationRecipients recipients;

    @Mock
    private NotificationPublisher notificationPublisher;

    private OccurrenceNotificationServiceImpl service;
    private GameSeries series;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        RruleValidator rruleValidator = new RruleValidator();
        service = new OccurrenceNotificationServiceImpl(
                gameSeriesRepository,
                new SeriesTimeZones(groupRepository, mock(PlaceTimeZones.class)),
                gameRepository,
                gameWriteGate,
                occurrenceRsvpRepository,
                sentRepository,
                new SeriesOccurrenceCalculator(rruleValidator, new WeeklyRruleExpander()),
                recipients,
                notificationPublisher);

        series = series(SERIES_ID);
        Group group = new Group();
        group.setId(GROUP_ID);
        group.setTimezone("America/New_York");
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(gameSeriesRepository.findByStatus(GameSeriesStatus.ACTIVE)).thenReturn(List.of(series));
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));
        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.of(GROUP_ID));
        when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(any(), any()))
                .thenReturn(List.of());
        when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(any(), any()))
                .thenReturn(Optional.empty());
        when(gameRepository.findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                        any(), any(), any()))
                .thenReturn(List.of());
        when(sentRepository.claim(any(), any(), anyString())).thenReturn(1);
        when(recipients.groupMembers(GROUP_ID)).thenReturn(Set.of(1L, 2L, 3L, 4L, 5L, 6L));
        when(recipients.gameRosters(any())).thenReturn(Set.of());
        stubLiveRsvps(
                rsvp(1L, RsvpStatus.YES),
                rsvp(2L, RsvpStatus.MAYBE),
                rsvp(3L, RsvpStatus.NO),
                rsvp(4L, RsvpStatus.WAITLIST),
                rsvp(7L, RsvpStatus.YES));
    }

    @Nested
    class FindDueReminders {

        @Test
        void unmaterializedOccurrenceStartingWithinTwoHours_isDue() {
            assertThat(service.findDueReminders(REMINDER_NOW)).containsExactly(new Unmaterialized(SERIES_ID, DATE));
        }

        @Test
        void startExactlyTwoHoursAway_isDue_startingNow_isNot() {
            assertThat(service.findDueReminders(START.minus(Duration.ofHours(2))))
                    .containsExactly(new Unmaterialized(SERIES_ID, DATE));
            assertThat(service.findDueReminders(START)).isEmpty();
        }

        @Test
        void skippedDate_isNotDue() {
            series.setSkipDates(new LocalDate[] {DATE});

            assertThat(service.findDueReminders(REMINDER_NOW)).isEmpty();
        }

        @Test
        void materializedDate_comesFromItsGameInsteadOfTheSeriesScan() {
            Game game = game(GameStatus.SCHEDULED, START);
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(game));
            when(gameRepository
                            .findBySourceSeriesIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                                    GameStatus.SCHEDULED, REMINDER_NOW, REMINDER_NOW.plus(Duration.ofHours(2))))
                    .thenReturn(List.of(game));

            assertThat(service.findDueReminders(REMINDER_NOW)).containsExactly(new Materialized(GAME_ID));
        }

        @Test
        @ExtendWith(OutputCaptureExtension.class)
        void brokenSeries_isSkippedWithoutBlockingOthers_andLoggedWithoutItsMessage(CapturedOutput output) {
            GameSeries broken = series(301L);
            broken.setRrule("FREQ=DAILY");
            when(gameSeriesRepository.findByStatus(GameSeriesStatus.ACTIVE)).thenReturn(List.of(broken, series));

            assertThat(service.findDueReminders(REMINDER_NOW)).containsExactly(new Unmaterialized(SERIES_ID, DATE));
            assertThat(output.getAll())
                    .contains("series 301 ")
                    .contains(RRuleInvalidException.class.getName() + "\n\tat ")
                    .doesNotContain("FREQ=DAILY");
        }
    }

    @Nested
    class FindDueUpcoming {

        @Test
        void occurrenceStartingWithinADay_isDue() {
            assertThat(service.findDueUpcoming(UPCOMING_NOW)).containsExactly(new Unmaterialized(SERIES_ID, DATE));
        }

        @Test
        void occurrenceAlreadyInsideTheReminderWindow_isNotDue() {
            assertThat(service.findDueUpcoming(REMINDER_NOW)).isEmpty();
        }
    }

    @Nested
    class SendReminder {

        @Test
        void unmaterialized_goesToYesMaybeAndSilentMembers_neverNoWaitlistOrFormerMembers() {
            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isTrue();

            verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            verify(sentRepository).claim(SERIES_ID, DATE, "GAME_SERIES_OCCURRENCE_REMINDER");
            Map<String, Object> tokens = Map.of("seriesId", SERIES_ID, "occurrenceDate", "2026-05-05");
            assertPublished(
                    NotificationTemplate.GAME_SERIES_OCCURRENCE_REMINDER,
                    Map.of(1L, tokens, 2L, tokens, 5L, tokens, 6L, tokens));
        }

        @Test
        void alreadyClaimed_sendsNothing() {
            when(sentRepository.claim(any(), any(), anyString())).thenReturn(0);

            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isFalse();
            verify(notificationPublisher, never()).publish(anyList());
        }

        @Test
        void outOfWindowSinceTheScan_isNotClaimed() {
            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), UPCOMING_NOW))
                    .isFalse();
            verify(sentRepository, never()).claim(any(), any(), anyString());
        }

        @Test
        void skippedOrEndedOrMaterializedSinceTheScan_isNotClaimed() {
            series.setSkipDates(new LocalDate[] {DATE});
            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isFalse();

            series.setSkipDates(new LocalDate[0]);
            series.setStatus(GameSeriesStatus.ENDED);
            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isFalse();

            series.setStatus(GameSeriesStatus.ACTIVE);
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, DATE))
                    .thenReturn(Optional.of(game(GameStatus.SCHEDULED, START)));
            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isFalse();

            verify(sentRepository, never()).claim(any(), any(), anyString());
        }

        @Test
        void materialized_goesToYesRespondersAndTheRoster_claimedOnTheOccurrence() {
            stored(game(GameStatus.SCHEDULED, START));
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(8L));

            assertThat(service.sendReminder(new Materialized(GAME_ID), REMINDER_NOW))
                    .isTrue();

            verify(sentRepository).claim(SERIES_ID, DATE, "GAME_SERIES_OCCURRENCE_REMINDER");
            Map<String, Object> tokens =
                    Map.of("seriesId", SERIES_ID, "occurrenceDate", "2026-05-05", "gameId", GAME_ID);
            assertPublished(NotificationTemplate.GAME_SERIES_OCCURRENCE_REMINDER, Map.of(1L, tokens, 8L, tokens));
        }

        @Test
        void materializedGameMovedAWeekLater_usesTheGamesOwnStart() {
            Instant movedStart = START.plus(Duration.ofDays(6));
            stored(game(GameStatus.SCHEDULED, movedStart));

            assertThat(service.sendReminder(new Materialized(GAME_ID), REMINDER_NOW))
                    .isFalse();
            assertThat(service.sendReminder(new Materialized(GAME_ID), movedStart.minus(Duration.ofHours(1))))
                    .isTrue();
        }

        @Test
        void materializedGameOfAnEndedSeries_isStillReminded() {
            series.setStatus(GameSeriesStatus.ENDED);
            stored(game(GameStatus.SCHEDULED, START));

            assertThat(service.sendReminder(new Materialized(GAME_ID), REMINDER_NOW))
                    .isTrue();
        }

        @Test
        void cancelledGame_isNotClaimed() {
            stored(game(GameStatus.CANCELLED, START));

            assertThat(service.sendReminder(new Materialized(GAME_ID), REMINDER_NOW))
                    .isFalse();
            verify(sentRepository, never()).claim(any(), any(), anyString());
        }

        @Test
        void emptyAudience_stillClaims_butPublishesNothing() {
            when(recipients.groupMembers(GROUP_ID)).thenReturn(Set.of());
            stubLiveRsvps();

            assertThat(service.sendReminder(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isTrue();
            verify(sentRepository).claim(SERIES_ID, DATE, "GAME_SERIES_OCCURRENCE_REMINDER");
            verify(notificationPublisher, never()).publish(anyList());
        }
    }

    @Nested
    class SendUpcoming {

        @Test
        void unmaterialized_goesToEveryMemberExceptThoseWhoSaidNo() {
            assertThat(service.sendUpcoming(new Unmaterialized(SERIES_ID, DATE), UPCOMING_NOW))
                    .isTrue();

            verify(sentRepository).claim(SERIES_ID, DATE, "GAME_SERIES_OCCURRENCE_UPCOMING");
            Map<String, Object> tokens = Map.of("seriesId", SERIES_ID, "occurrenceDate", "2026-05-05");
            assertPublished(
                    NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING,
                    Map.of(1L, tokens, 2L, tokens, 4L, tokens, 5L, tokens, 6L, tokens));
        }

        @Test
        void materialized_goesToAttendeesOnly() {
            stored(game(GameStatus.SCHEDULED, START));
            when(recipients.gameRosters(GAME_ID)).thenReturn(Set.of(2L));

            assertThat(service.sendUpcoming(new Materialized(GAME_ID), UPCOMING_NOW))
                    .isTrue();

            Map<String, Object> tokens =
                    Map.of("seriesId", SERIES_ID, "occurrenceDate", "2026-05-05", "gameId", GAME_ID);
            assertPublished(NotificationTemplate.GAME_SERIES_OCCURRENCE_UPCOMING, Map.of(1L, tokens, 2L, tokens));
        }

        @Test
        void insideTheReminderWindow_isNotClaimed() {
            assertThat(service.sendUpcoming(new Unmaterialized(SERIES_ID, DATE), REMINDER_NOW))
                    .isFalse();
            verify(sentRepository, never()).claim(any(), any(), anyString());
        }
    }

    private void stored(Game game) {
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(locked(game)));
    }

    private void stubLiveRsvps(OccurrenceRsvp... rsvps) {
        when(occurrenceRsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(
                        Set.of(SERIES_ID), Set.of(DATE)))
                .thenReturn(new ArrayList<>(List.of(rsvps)));
    }

    @SuppressWarnings("unchecked")
    private void assertPublished(NotificationTemplate template, Map<Long, Map<String, Object>> expected) {
        ArgumentCaptor<List<CreateNotificationRequest>> captor = ArgumentCaptor.forClass(List.class);
        verify(notificationPublisher).publish(captor.capture());
        Map<Long, Map<String, Object>> actual = new HashMap<>();
        for (CreateNotificationRequest request : captor.getValue()) {
            assertThat(request.causeId()).isNotNull();
            assertThat(request.template()).isEqualTo(template);
            actual.put(request.recipientId(), request.tokenMap());
        }
        assertThat(actual).isEqualTo(expected);
    }

    private static GameSeries series(Long id) {
        GameSeries s = new GameSeries();
        s.setId(id);
        s.setGroupId(GROUP_ID);
        s.setRrule("FREQ=WEEKLY;BYDAY=TU");
        s.setDtstart(DTSTART);
        s.setDurationMinutes(90);
        s.setSportType(SportType.BASKETBALL);
        s.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
        s.setStatus(GameSeriesStatus.ACTIVE);
        return s;
    }

    private static Game game(GameStatus status, Instant startDate) {
        Game g = new Game();
        g.setId(GAME_ID);
        g.setSourceSeriesId(SERIES_ID);
        g.setSourceOccurrenceDate(DATE);
        g.setGroupId(GROUP_ID);
        g.setGameStatus(status);
        g.setStartDate(startDate);
        return g;
    }

    private static OccurrenceRsvp rsvp(Long userId, RsvpStatus status) {
        OccurrenceRsvp r = new OccurrenceRsvp();
        r.setSeriesId(SERIES_ID);
        r.setLocalOccurrenceDate(DATE);
        r.setUserId(userId);
        r.changeStatus(status, Instant.EPOCH);
        return r;
    }
}
