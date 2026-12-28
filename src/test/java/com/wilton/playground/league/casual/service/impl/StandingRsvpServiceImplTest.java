package com.wilton.playground.league.casual.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.domain.StandingRsvp;
import com.wilton.playground.league.casual.event.WaitlistPromotedEvent;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.repository.StandingRsvpRepository;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.rrule.WeeklyRruleExpander;
import com.wilton.playground.league.casual.service.dto.UpsertStandingRsvpRequest;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class StandingRsvpServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long OTHER_ID = 8L;
    private static final Long THIRD_ID = 9L;
    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-10T12:00:00Z"), ZoneOffset.UTC);

    private static final LocalDate MAY_11 = LocalDate.of(2026, 5, 11);
    private static final LocalDate MAY_18 = LocalDate.of(2026, 5, 18);
    private static final Instant T0 = Instant.parse("2026-05-01T00:00:00Z");

    @Mock
    private StandingRsvpRepository standingRsvpRepository;

    @Mock
    private OccurrenceRsvpRepository rsvpRepository;

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private SeriesAccess seriesAccess;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GroupMembershipRepository membershipRepository;

    private StandingRsvpServiceImpl service;
    private GameSeries series;
    private List<OccurrenceRsvp> windowRows;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        RruleValidator validator = new RruleValidator();
        service = new StandingRsvpServiceImpl(
                standingRsvpRepository,
                rsvpRepository,
                gameSeriesRepository,
                new SeriesTimeZones(groupRepository, mock(PlaceTimeZones.class)),
                gameRepository,
                seriesAccess,
                new OccurrenceWaitlist(eventPublisher, membershipRepository),
                new SeriesOccurrenceCalculator(validator, new WeeklyRruleExpander()),
                CLOCK);

        series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setRrule("FREQ=WEEKLY;BYDAY=MO");
        series.setDtstart(LocalDateTime.parse("2026-04-20T18:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.TENNIS);
        series.setGameDefaults(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
        series.setMaxParticipants(2);
        series.setStatus(GameSeriesStatus.ACTIVE);
        when(seriesAccess.lockAsActiveMember(eq(SERIES_ID), any(), any())).thenReturn(series);
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));

        Group group = new Group();
        group.setId(GROUP_ID);
        group.setTimezone("America/New_York");
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(eq(GROUP_ID), any()))
                .thenReturn(Optional.of(new GroupMembership()));

        windowRows = new ArrayList<>();
        when(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateIn(eq(SERIES_ID), any()))
                .thenAnswer(_ -> new ArrayList<>(windowRows));
        when(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(eq(SERIES_ID), any()))
                .thenAnswer(inv -> windowRows.stream()
                        .filter(r ->
                                r.getLocalOccurrenceDate().equals(inv.getArgument(1)) && r.getTombstonedAt() == null)
                        .toList());
        when(rsvpRepository.save(any(OccurrenceRsvp.class))).thenAnswer(inv -> {
            OccurrenceRsvp r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(nextId++);
            }
            return r;
        });
        when(standingRsvpRepository.save(any(StandingRsvp.class))).thenAnswer(inv -> {
            StandingRsvp s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(nextId++);
            }
            return s;
        });
    }

    private static PlaygroundPrincipal caller() {
        return TestConstants.principal(CALLER_ID);
    }

    private OccurrenceRsvp row(
            Long userId, LocalDate date, RsvpStatus status, RsvpSource source, Instant waitlistedAt) {
        OccurrenceRsvp row = new OccurrenceRsvp();
        row.setId(nextId++);
        row.setSeriesId(SERIES_ID);
        row.setLocalOccurrenceDate(date);
        row.setUserId(userId);
        row.setSource(source);
        row.changeStatus(status, waitlistedAt);
        windowRows.add(row);
        return row;
    }

    private StandingRsvp existingStanding(RsvpStatus defaultStatus, LocalDate startsFrom) {
        StandingRsvp standing = new StandingRsvp();
        standing.setId(nextId++);
        standing.setSeriesId(SERIES_ID);
        standing.setUserId(CALLER_ID);
        standing.setDefaultStatus(defaultStatus);
        standing.setStartsFromDate(startsFrom);
        when(standingRsvpRepository.findBySeriesIdAndUserId(SERIES_ID, CALLER_ID))
                .thenReturn(Optional.of(standing));
        return standing;
    }

    private void stubMyDerivedRows(OccurrenceRsvp... rows) {
        when(rsvpRepository.findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(
                        SERIES_ID, CALLER_ID, RsvpSource.STANDING_DERIVED))
                .thenReturn(List.of(rows));
    }

    private List<OccurrenceRsvp> savedRows() {
        ArgumentCaptor<OccurrenceRsvp> saved = ArgumentCaptor.forClass(OccurrenceRsvp.class);
        verify(rsvpRepository, atLeast(0)).save(saved.capture());
        return saved.getAllValues();
    }

    private static UpsertStandingRsvpRequest standing(RsvpStatus status, LocalDate startsFrom) {
        return new UpsertStandingRsvpRequest(SERIES_ID, status, startsFrom);
    }

    @Nested
    class Upsert {

        @Test
        void waitlistDefault_isRejectedBeforeAnyLock() {
            assertThatThrownBy(() -> service.upsertStandingRsvp(standing(RsvpStatus.WAITLIST, null), caller()))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(seriesAccess, never()).lockAsActiveMember(any(), any(), any());
        }

        @Test
        void endedSeries_isRejected() {
            series.setStatus(GameSeriesStatus.ENDED);

            assertThatThrownBy(() -> service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller()))
                    .isInstanceOf(GameSeriesEndedException.class);
            verify(seriesAccess).lockAsActiveMember(eq(SERIES_ID), eq(PlaygroundResourceAction.STANDING_RSVP), any());
        }

        @Test
        void newStanding_derivesRowsOntoEveryWindowOccurrence() {
            StandingRsvp result = service.upsertStandingRsvp(standing(RsvpStatus.MAYBE, null), caller());

            assertThat(result.getDefaultStatus()).isEqualTo(RsvpStatus.MAYBE);
            List<OccurrenceRsvp> saved = savedRows();
            assertThat(saved).extracting(OccurrenceRsvp::getLocalOccurrenceDate).containsExactly(MAY_11, MAY_18);
            assertThat(saved).allSatisfy(r -> {
                assertThat(r.getUserId()).isEqualTo(CALLER_ID);
                assertThat(r.getStatus()).isEqualTo(RsvpStatus.MAYBE);
                assertThat(r.getSource()).isEqualTo(RsvpSource.STANDING_DERIVED);
            });
            verify(standingRsvpRepository, never()).findBySeriesId(any());
        }

        @Test
        void aSeriesWithAZoneOfItsOwn_countsTheWindowFromTheDayThere() {
            series.setTimeZone("Pacific/Kiritimati");

            service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller());

            assertThat(savedRows())
                    .extracting(OccurrenceRsvp::getLocalOccurrenceDate)
                    .containsExactly(MAY_11, MAY_18, LocalDate.of(2026, 5, 25));
        }

        @Test
        void skippedAndMaterializedDates_areNotDerived() {
            series.setSkipDates(new LocalDate[] {MAY_11});
            Game game = new Game();
            game.setSourceOccurrenceDate(MAY_18);
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDateIn(eq(SERIES_ID), any()))
                    .thenReturn(List.of(game));

            service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller());

            assertThat(savedRows()).isEmpty();
        }

        @Test
        void startsFromDate_limitsDerivation() {
            service.upsertStandingRsvp(standing(RsvpStatus.YES, MAY_18), caller());

            assertThat(savedRows())
                    .extracting(OccurrenceRsvp::getLocalOccurrenceDate)
                    .containsExactly(MAY_18);
        }

        @Test
        void existingAnswers_areNeverTouched_tombstonedCountsAsAnswered() {
            OccurrenceRsvp explicitNo = row(CALLER_ID, MAY_11, RsvpStatus.NO, RsvpSource.EXPLICIT, null);
            OccurrenceRsvp tombstoned = row(CALLER_ID, MAY_18, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            tombstoned.setTombstonedAt(T0);

            service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller());

            assertThat(savedRows()).isEmpty();
            assertThat(explicitNo.getStatus()).isEqualTo(RsvpStatus.NO);
        }

        @Test
        void standingYesAtCap_derivesWaitlist() {
            row(OTHER_ID, MAY_18, RsvpStatus.YES, RsvpSource.EXPLICIT, null);
            row(THIRD_ID, MAY_18, RsvpStatus.YES, RsvpSource.EXPLICIT, null);

            service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller());

            List<OccurrenceRsvp> saved = savedRows();
            assertThat(saved).hasSize(2);
            assertThat(saved.get(0).getLocalOccurrenceDate()).isEqualTo(MAY_11);
            assertThat(saved.get(0).getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(saved.get(1).getLocalOccurrenceDate()).isEqualTo(MAY_18);
            assertThat(saved.get(1).getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(saved.get(1).getWaitlistedAt()).isEqualTo(CLOCK.instant());
        }

        @Test
        void unchangedResave_doesNotReconcile() {
            existingStanding(RsvpStatus.YES, null);

            service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller());

            verify(rsvpRepository, never())
                    .findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(any(), any(), any());
        }

        @Test
        void startsFromDateOnlyEdit_keepsHeldYes_andQueuePosition() {
            existingStanding(RsvpStatus.YES, null);
            OccurrenceRsvp heldYes = row(CALLER_ID, MAY_11, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            OccurrenceRsvp queued = row(CALLER_ID, MAY_18, RsvpStatus.WAITLIST, RsvpSource.STANDING_DERIVED, T0);
            row(OTHER_ID, MAY_11, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, T0);
            stubMyDerivedRows(heldYes, queued);

            service.upsertStandingRsvp(standing(RsvpStatus.YES, MAY_11), caller());

            assertThat(heldYes.getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(queued.getWaitlistedAt()).isEqualTo(T0);
            verify(rsvpRepository, never()).delete(any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void yesToNo_transitionsInPlace_promotingTheWaitlist_keepingSource() {
            existingStanding(RsvpStatus.YES, null);
            OccurrenceRsvp derivedYes = row(CALLER_ID, MAY_11, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            OccurrenceRsvp queued = row(OTHER_ID, MAY_11, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, T0);
            stubMyDerivedRows(derivedYes);

            service.upsertStandingRsvp(standing(RsvpStatus.NO, null), caller());

            assertThat(derivedYes.getStatus()).isEqualTo(RsvpStatus.NO);
            assertThat(derivedYes.getSource()).isEqualTo(RsvpSource.STANDING_DERIVED);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(eventPublisher)
                    .publishEvent(sameEventAs(new WaitlistPromotedEvent(SERIES_ID, MAY_11, OTHER_ID, null)));
            verify(rsvpRepository, never()).delete(any());
        }

        @Test
        void noToYesAtCap_waitlists() {
            existingStanding(RsvpStatus.NO, null);
            OccurrenceRsvp derivedNo = row(CALLER_ID, MAY_18, RsvpStatus.NO, RsvpSource.STANDING_DERIVED, null);
            row(OTHER_ID, MAY_18, RsvpStatus.YES, RsvpSource.EXPLICIT, null);
            row(THIRD_ID, MAY_18, RsvpStatus.YES, RsvpSource.EXPLICIT, null);
            stubMyDerivedRows(derivedNo);

            service.upsertStandingRsvp(standing(RsvpStatus.YES, null), caller());

            assertThat(derivedNo.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(derivedNo.getWaitlistedAt()).isEqualTo(CLOCK.instant());
        }

        @Test
        void tombstonedDerivedRows_areDeletedOnAnyChange_withoutLockingTheirOccurrence() {
            existingStanding(RsvpStatus.YES, null);
            OccurrenceRsvp tombstoned = row(CALLER_ID, MAY_18, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            tombstoned.setTombstonedAt(T0);
            stubMyDerivedRows(tombstoned);

            service.upsertStandingRsvp(standing(RsvpStatus.NO, null), caller());

            verify(rsvpRepository).delete(tombstoned);
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, MAY_18);
        }

        @Test
        void rowsBeforeTheNewStart_areDeleted_withPromotion() {
            existingStanding(RsvpStatus.YES, null);
            OccurrenceRsvp early = row(CALLER_ID, MAY_11, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            OccurrenceRsvp queued = row(OTHER_ID, MAY_11, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, T0);
            OccurrenceRsvp kept = row(CALLER_ID, MAY_18, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            stubMyDerivedRows(early, kept);

            service.upsertStandingRsvp(standing(RsvpStatus.YES, MAY_18), caller());

            verify(rsvpRepository).delete(early);
            verify(rsvpRepository, never()).delete(kept);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }
    }

    @Nested
    class Remove {

        @Test
        void none_returnsFalse() {
            assertThat(service.removeStandingRsvp(SERIES_ID, caller())).isFalse();
            verify(standingRsvpRepository, never()).delete(any());
        }

        @Test
        void activeSeries_dropsFutureDerivedRowsWithPromotion_andDeletesTheStanding() {
            StandingRsvp standing = existingStanding(RsvpStatus.YES, null);
            OccurrenceRsvp derivedYes = row(CALLER_ID, MAY_11, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            OccurrenceRsvp queued = row(OTHER_ID, MAY_11, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, T0);
            OccurrenceRsvp past =
                    row(CALLER_ID, LocalDate.of(2026, 5, 4), RsvpStatus.YES, RsvpSource.STANDING_DERIVED, null);
            stubMyDerivedRows(derivedYes, past);

            assertThat(service.removeStandingRsvp(SERIES_ID, caller())).isTrue();

            verify(rsvpRepository).delete(derivedYes);
            verify(rsvpRepository, never()).delete(past);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(standingRsvpRepository).delete(standing);
        }

        @Test
        void endedSeries_deletesOnlyTheStanding() {
            series.setStatus(GameSeriesStatus.ENDED);
            StandingRsvp standing = existingStanding(RsvpStatus.YES, null);

            assertThat(service.removeStandingRsvp(SERIES_ID, caller())).isTrue();

            verify(standingRsvpRepository).delete(standing);
            verify(rsvpRepository, never())
                    .findBySeriesIdAndUserIdAndSourceAndResolvedToGameIdIsNull(any(), any(), any());
        }
    }

    @Nested
    class Sweep {

        @Test
        void locksFirst_thenReturnsOnEnded_withoutLoadingStandings() {
            series.setStatus(GameSeriesStatus.ENDED);

            service.sweepForSeries(SERIES_ID);

            verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            verify(standingRsvpRepository, never()).findBySeriesId(any());
        }

        @Test
        void appliesEveryStandingInIdOrder_loadingTheWindowOnce_lastSlotIsDeterministic() {
            StandingRsvp third = standingOf(THIRD_ID, 30L);
            StandingRsvp first = standingOf(CALLER_ID, 10L);
            StandingRsvp second = standingOf(OTHER_ID, 20L);
            when(standingRsvpRepository.findBySeriesId(SERIES_ID)).thenReturn(List.of(third, first, second));

            service.sweepForSeries(SERIES_ID);

            verify(rsvpRepository, times(1)).findBySeriesIdAndLocalOccurrenceDateIn(eq(SERIES_ID), any());
            List<OccurrenceRsvp> may18 = savedRows().stream()
                    .filter(r -> r.getLocalOccurrenceDate().equals(MAY_18))
                    .toList();
            assertThat(may18).extracting(OccurrenceRsvp::getUserId).containsExactly(CALLER_ID, OTHER_ID, THIRD_ID);
            assertThat(may18)
                    .extracting(OccurrenceRsvp::getStatus)
                    .containsExactly(RsvpStatus.YES, RsvpStatus.YES, RsvpStatus.WAITLIST);
            InOrder order = inOrder(gameSeriesRepository, standingRsvpRepository);
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            order.verify(standingRsvpRepository).findBySeriesId(SERIES_ID);
        }

        private StandingRsvp standingOf(Long userId, Long id) {
            StandingRsvp standing = new StandingRsvp();
            standing.setId(id);
            standing.setSeriesId(SERIES_ID);
            standing.setUserId(userId);
            standing.setDefaultStatus(RsvpStatus.YES);
            return standing;
        }
    }

    @Nested
    class Reads {

        @Test
        void anonymous_isEmptyWithoutQuerying() {
            assertThat(service.findMineForSeries(Set.of(SERIES_ID), null)).isEmpty();
            verify(standingRsvpRepository, never()).findBySeriesIdInAndUserId(any(), any());
        }

        @Test
        void keyedBySeries() {
            StandingRsvp standing = new StandingRsvp();
            standing.setSeriesId(SERIES_ID);
            when(standingRsvpRepository.findBySeriesIdInAndUserId(Set.of(SERIES_ID), CALLER_ID))
                    .thenReturn(List.of(standing));

            assertThat(service.findMineForSeries(Set.of(SERIES_ID), caller())).containsEntry(SERIES_ID, standing);
        }
    }
}
