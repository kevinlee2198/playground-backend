package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpSource;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.event.WaitlistPromotedEvent;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class OccurrenceWaitlistTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final LocalDate DATE = LocalDate.of(2026, 5, 18);
    private static final Instant T0 = Instant.parse("2026-05-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-05-10T00:00:00Z");

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GroupMembershipRepository membershipRepository;

    private OccurrenceWaitlist waitlist;
    private GameSeries series;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        waitlist = new OccurrenceWaitlist(eventPublisher, membershipRepository);
        series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setMaxParticipants(2);
        when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(eq(GROUP_ID), any()))
                .thenReturn(Optional.of(new GroupMembership()));
    }

    private OccurrenceRsvp row(Long userId, RsvpStatus status, String guestName, Instant waitlistedAt) {
        OccurrenceRsvp row = new OccurrenceRsvp();
        row.setId(nextId++);
        row.setSeriesId(SERIES_ID);
        row.setLocalOccurrenceDate(DATE);
        row.setUserId(userId);
        row.setGuestName(guestName);
        row.setSource(RsvpSource.EXPLICIT);
        row.changeStatus(status, waitlistedAt);
        return row;
    }

    private OccurrenceRsvp yes(Long userId) {
        return row(userId, RsvpStatus.YES, null, null);
    }

    private OccurrenceRsvp waitlisted(Long userId, String guestName, Instant since) {
        return row(userId, RsvpStatus.WAITLIST, guestName, since);
    }

    @Nested
    class EffectiveYes {

        @Test
        void underCap_isYes() {
            assertThat(waitlist.effectiveYes(series, List.of(yes(1L)), yes(2L))).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void atCap_isWaitlist() {
            assertThat(waitlist.effectiveYes(series, List.of(yes(1L), yes(2L)), yes(3L)))
                    .isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void partyOfTwoWithOneSlotLeft_isWaitlist_allOrNothing() {
            OccurrenceRsvp party = row(3L, RsvpStatus.NO, "Alice", null);

            assertThat(waitlist.effectiveYes(series, List.of(yes(1L)), party)).isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void guestOnAHeldYesAtCap_waitlistsTheParty() {
            OccurrenceRsvp mine = yes(2L);
            mine.setGuestName("Alice");

            assertThat(waitlist.effectiveYes(series, List.of(yes(1L), mine), mine))
                    .isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void ownHeldSlotDoesNotCountAgainstItself() {
            series.setMaxParticipants(1);
            OccurrenceRsvp mine = yes(1L);

            assertThat(waitlist.effectiveYes(series, List.of(mine), mine)).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void guestsHoldSlots() {
            OccurrenceRsvp withGuest = yes(1L);
            withGuest.setGuestName("Bob");

            assertThat(waitlist.effectiveYes(series, List.of(withGuest), yes(2L)))
                    .isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void noCap_neverWaitlists() {
            series.setMaxParticipants(null);

            assertThat(waitlist.effectiveYes(series, List.of(yes(1L), yes(2L), yes(3L)), yes(4L)))
                    .isEqualTo(RsvpStatus.YES);
        }
    }

    @Nested
    class PromoteUpToCap {

        @Test
        void oldestByWaitlistedAt_thenId_notByCreationOrder() {
            OccurrenceRsvp later = waitlisted(1L, null, T0.plusSeconds(10));
            OccurrenceRsvp earlier = waitlisted(2L, null, T0);
            List<OccurrenceRsvp> rows = new ArrayList<>(List.of(later, earlier, yes(3L)));

            List<OccurrenceRsvp> promoted = waitlist.promoteUpToCap(series, DATE, rows, null, NOW);

            assertThat(promoted).containsExactly(earlier);
            assertThat(earlier.getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(earlier.getWaitlistedAt()).isNull();
            assertThat(later.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void sameWaitlistedAt_breaksTiesOnId() {
            OccurrenceRsvp first = waitlisted(1L, null, T0);
            OccurrenceRsvp second = waitlisted(2L, null, T0);

            assertThat(waitlist.promoteUpToCap(series, DATE, List.of(second, first, yes(3L)), null, NOW))
                    .containsExactly(first);
        }

        @Test
        void partyThatDoesNotFitIsSkipped_smallerPartyBehindTakesTheRoom() {
            OccurrenceRsvp pair = waitlisted(1L, "Alice", T0);
            OccurrenceRsvp single = waitlisted(2L, null, T0.plusSeconds(1));

            List<OccurrenceRsvp> promoted =
                    waitlist.promoteUpToCap(series, DATE, List.of(pair, single, yes(3L)), null, NOW);

            assertThat(promoted).containsExactly(single);
            assertThat(pair.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void promotesOnlyWhileUnderTheCurrentCap_loweredCapAppliesByAttrition() {
            series.setMaxParticipants(2);
            OccurrenceRsvp queued = waitlisted(4L, null, T0);

            assertThat(waitlist.promoteUpToCap(series, DATE, List.of(yes(1L), yes(2L), yes(3L), queued), null, NOW))
                    .isEmpty();
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void promotesSeveralWhenRoomAllows_andKeepsSource() {
            series.setMaxParticipants(3);
            OccurrenceRsvp derived = waitlisted(1L, null, T0);
            derived.setSource(RsvpSource.STANDING_DERIVED);
            OccurrenceRsvp explicit = waitlisted(2L, null, T0.plusSeconds(1));
            OccurrenceRsvp third = waitlisted(3L, null, T0.plusSeconds(2));

            List<OccurrenceRsvp> promoted =
                    waitlist.promoteUpToCap(series, DATE, List.of(derived, explicit, third, yes(9L)), null, NOW);

            assertThat(promoted).containsExactly(derived, explicit);
            assertThat(derived.getSource()).isEqualTo(RsvpSource.STANDING_DERIVED);
            assertThat(third.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void noCap_promotesEveryone() {
            series.setMaxParticipants(null);

            assertThat(waitlist.promoteUpToCap(
                            series, DATE, List.of(waitlisted(1L, "A", T0), waitlisted(2L, null, T0)), null, NOW))
                    .hasSize(2);
        }

        @Test
        void skipsDepartedMembers() {
            OccurrenceRsvp departed = waitlisted(1L, null, T0);
            OccurrenceRsvp active = waitlisted(2L, null, T0.plusSeconds(1));
            when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(GROUP_ID, 1L))
                    .thenReturn(Optional.empty());

            assertThat(waitlist.promoteUpToCap(series, DATE, List.of(departed, active, yes(3L)), null, NOW))
                    .containsExactly(active);
            assertThat(departed.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void publishesOneEventPerPromotion_carryingTheGameId() {
            series.setMaxParticipants(null);
            waitlist.promoteUpToCap(
                    series, DATE, List.of(waitlisted(1L, null, T0), waitlisted(2L, null, T0)), 900L, NOW);

            ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
            verify(eventPublisher, times(2)).publishEvent(events.capture());
            assertThat(events.getAllValues())
                    .usingRecursiveFieldByFieldElementComparatorIgnoringFields("eventId")
                    .containsExactly(
                            new WaitlistPromotedEvent(SERIES_ID, DATE, 1L, 900L),
                            new WaitlistPromotedEvent(SERIES_ID, DATE, 2L, 900L));
        }
    }
}
