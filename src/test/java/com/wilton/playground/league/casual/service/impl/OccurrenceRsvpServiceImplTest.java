package com.wilton.playground.league.casual.service.impl;

import static com.wilton.playground.common.test.EventMatchers.sameEventAs;
import static com.wilton.playground.core.service.GameParentLocks.lockOf;
import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.IndividualParticipantRepository;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameWriteGate;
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
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpRequest;
import com.wilton.playground.league.casual.service.dto.UpsertOccurrenceRsvpResult;
import com.wilton.playground.league.casual.service.dto.WithdrawalResult;
import com.wilton.playground.league.exception.GameNotScheduledException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceAlreadyMaterializedException;
import com.wilton.playground.league.exception.OccurrenceAlreadyStartedException;
import com.wilton.playground.league.exception.OccurrenceNotMaterializedException;
import com.wilton.playground.league.exception.OccurrenceRsvpNotFoundException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;

class OccurrenceRsvpServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long OTHER_ID = 8L;
    private static final Long THIRD_ID = 9L;
    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final Long GAME_ID = 900L;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-12T02:00:00Z"), ZoneOffset.UTC);

    private static final LocalDate STARTED = LocalDate.of(2026, 5, 11);
    private static final LocalDate DATE = LocalDate.of(2026, 5, 18);
    private static final Instant T0 = Instant.parse("2026-05-01T00:00:00Z");

    @Mock
    private OccurrenceRsvpRepository rsvpRepository;

    @Mock
    private StandingRsvpRepository standingRsvpRepository;

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GroupMembershipRepository membershipRepository;

    @Mock
    private SeriesAccess seriesAccess;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private IndividualParticipantRepository individualParticipantRepository;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private OccurrenceRsvpServiceImpl service;
    private GameSeries series;
    private List<OccurrenceRsvp> rows;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new OccurrenceRsvpServiceImpl(
                rsvpRepository,
                standingRsvpRepository,
                gameSeriesRepository,
                new SeriesTimeZones(groupRepository, mock(PlaceTimeZones.class)),
                seriesAccess,
                new OccurrenceWaitlist(eventPublisher, membershipRepository),
                new SeriesOccurrenceCalculator(new RruleValidator(), new WeeklyRruleExpander()),
                gameRepository,
                gameMetadataService,
                gameWriteGate,
                gameParticipantService,
                individualParticipantRepository,
                ownerArchiveGate,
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
        when(seriesAccess.lockAsActiveMemberOfActiveGroup(eq(SERIES_ID), any(), any()))
                .thenReturn(series);

        Group group = new Group();
        group.setId(GROUP_ID);
        group.setTimezone("America/New_York");
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(membershipRepository.findByGroupIdAndUserIdAndDepartedAtIsNull(eq(GROUP_ID), any()))
                .thenReturn(Optional.of(new GroupMembership()));

        rows = new ArrayList<>();
        when(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(eq(SERIES_ID), any()))
                .thenAnswer(_ -> new ArrayList<>(rows));
        when(rsvpRepository.save(any(OccurrenceRsvp.class))).thenAnswer(inv -> {
            OccurrenceRsvp r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(nextId++);
            }
            return r;
        });
    }

    private static PlaygroundPrincipal caller() {
        return TestConstants.principal(CALLER_ID);
    }

    private static boolean isSystem(PlaygroundPrincipal p) {
        return SecurityConstants.SYSTEM_USER_ID.equals(p.id());
    }

    private OccurrenceRsvp row(
            Long userId, RsvpStatus status, RsvpSource source, String guestName, Instant waitlistedAt) {
        OccurrenceRsvp row = new OccurrenceRsvp();
        row.setId(nextId++);
        row.setSeriesId(SERIES_ID);
        row.setLocalOccurrenceDate(DATE);
        row.setUserId(userId);
        row.setSource(source);
        row.setGuestName(guestName);
        row.changeStatus(status, waitlistedAt);
        rows.add(row);
        return row;
    }

    private OccurrenceRsvp yes(Long userId) {
        return row(userId, RsvpStatus.YES, RsvpSource.EXPLICIT, null, null);
    }

    private OccurrenceRsvp waitlisted(Long userId, String guestName) {
        return row(userId, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, guestName, T0);
    }

    private static UpsertOccurrenceRsvpRequest answer(RsvpStatus status, String guestName) {
        return new UpsertOccurrenceRsvpRequest(SERIES_ID, DATE, status, guestName);
    }

    private Game scheduledGame(Instant start) {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setGameStatus(GameStatus.SCHEDULED);
        game.setStartDate(start);
        game.setSportType(SportType.TENNIS);
        when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, DATE))
                .thenReturn(Optional.of(game));
        when(gameRepository.findWithLockBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, DATE))
                .thenReturn(Optional.of(game));
        return game;
    }

    private void singlesGame(Game game) {
        TennisGameMetadata metadata = new TennisGameMetadata();
        metadata.setFormat(TennisFormat.SINGLES);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(metadata);
        when(gameWriteGate.lockForWrite(game.getId())).thenReturn(Optional.of(locked(game)));
    }

    private void teamGame(Game game) {
        BasketballGameMetadata metadata = new BasketballGameMetadata();
        metadata.setFormat(BasketballFormat.FIVE_ON_FIVE);
        when(gameMetadataService.getGameMetadata(game)).thenReturn(metadata);
    }

    @Nested
    class Upsert {

        @Test
        void inputIsValidatedBeforeAnyLock() {
            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.NO, "Alice"), caller()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, "   "), caller()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, "x".repeat(51)), caller()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.WAITLIST, null), caller()))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(seriesAccess, never()).lockAsActiveMember(any(), any(), any());
        }

        @Test
        void activeMemberAccess_thenRowLock() {
            service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            InOrder order = inOrder(seriesAccess, rsvpRepository);
            order.verify(seriesAccess).lockAsActiveMember(eq(SERIES_ID), eq(PlaygroundResourceAction.RSVP), any());
            order.verify(rsvpRepository).findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE);
        }

        @Test
        void nonMember_isNotFound_withoutRowLock() {
            when(seriesAccess.lockAsActiveMember(eq(SERIES_ID), any(), any()))
                    .thenThrow(new GameSeriesNotFoundException(SERIES_ID));

            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(any(), any());
        }

        @Test
        void endedSeries_isRejected() {
            series.setStatus(GameSeriesStatus.ENDED);

            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller()))
                    .isInstanceOf(GameSeriesEndedException.class);
        }

        @Test
        void skippedDate_isRejected() {
            series.setSkipDates(new LocalDate[] {DATE});

            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller()))
                    .isInstanceOf(OccurrenceSkippedException.class);
        }

        @Test
        void nonOccurrenceDate_isRejected() {
            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(
                            new UpsertOccurrenceRsvpRequest(SERIES_ID, DATE.plusDays(1), RsvpStatus.YES, null),
                            caller()))
                    .isInstanceOf(InvalidOccurrenceDateException.class);
        }

        @Test
        void startedOccurrence_isRejected() {
            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(
                            new UpsertOccurrenceRsvpRequest(SERIES_ID, STARTED, RsvpStatus.NO, null), caller()))
                    .isInstanceOf(OccurrenceAlreadyStartedException.class)
                    .satisfies(e -> assertThat(((OccurrenceAlreadyStartedException) e).getStartInstant())
                            .isEqualTo(Instant.parse("2026-05-11T22:00:00Z")));
        }

        @Test
        void materializedOccurrence_isRejected_probedAfterTheSeriesLock() {
            scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));

            assertThatThrownBy(() -> service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller()))
                    .isInstanceOf(OccurrenceAlreadyMaterializedException.class);
            InOrder order = inOrder(seriesAccess, gameRepository);
            order.verify(seriesAccess).lockAsActiveMember(any(), any(), any());
            order.verify(gameRepository).findBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, DATE);
        }

        @Test
        void yesUnderCap_createsAnExplicitYesRow() {
            UpsertOccurrenceRsvpResult result = service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, "Alice"), caller());

            OccurrenceRsvp rsvp = result.rsvp();
            assertThat(rsvp.getSeriesId()).isEqualTo(SERIES_ID);
            assertThat(rsvp.getLocalOccurrenceDate()).isEqualTo(DATE);
            assertThat(rsvp.getUserId()).isEqualTo(CALLER_ID);
            assertThat(rsvp.getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(rsvp.getSource()).isEqualTo(RsvpSource.EXPLICIT);
            assertThat(rsvp.getGuestName()).isEqualTo("Alice");
            assertThat(rsvp.getWaitlistedAt()).isNull();
            assertThat(result.wasWaitlisted()).isFalse();
            verify(rsvpRepository).save(rsvp);
        }

        @Test
        void yesAtCap_isWaitlisted_withWaitlistedAtNow() {
            yes(OTHER_ID);
            yes(THIRD_ID);

            UpsertOccurrenceRsvpResult result = service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            assertThat(result.rsvp().getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(result.rsvp().getWaitlistedAt()).isEqualTo(CLOCK.instant());
            assertThat(result.wasWaitlisted()).isTrue();
        }

        @Test
        void partyOfTwoWithOneSlot_isWaitlisted() {
            yes(OTHER_ID);

            assertThat(service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, "Alice"), caller())
                            .wasWaitlisted())
                    .isTrue();
        }

        @Test
        void repeatedYesWhileWaitlisted_keepsQueuePosition() {
            yes(OTHER_ID);
            yes(THIRD_ID);
            OccurrenceRsvp mine = waitlisted(CALLER_ID, null);

            UpsertOccurrenceRsvpResult result = service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            assertThat(result.rsvp()).isSameAs(mine);
            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(mine.getWaitlistedAt()).isEqualTo(T0);
            assertThat(result.wasWaitlisted()).isTrue();
        }

        @Test
        void yesToNo_promotesTheOldestWaitlistedParty_withNullGameId() {
            yes(CALLER_ID);
            yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);

            service.upsertOccurrenceRsvp(answer(RsvpStatus.NO, null), caller());

            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(eventPublisher)
                    .publishEvent(sameEventAs(new WaitlistPromotedEvent(SERIES_ID, DATE, THIRD_ID, null)));
        }

        @Test
        void yesToYes_doesNotPromote() {
            yes(CALLER_ID);
            yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);

            service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void waitlistToNo_doesNotPromote() {
            yes(OTHER_ID);
            yes(THIRD_ID);
            waitlisted(CALLER_ID, null);
            OccurrenceRsvp behindMe = waitlisted(10L, null);

            service.upsertOccurrenceRsvp(answer(RsvpStatus.NO, null), caller());

            assertThat(behindMe.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void heldYesUnderALoweredCap_staysYesOnReTap_noDemotion() {
            series.setMaxParticipants(1);
            OccurrenceRsvp mine = yes(CALLER_ID);
            yes(OTHER_ID);

            UpsertOccurrenceRsvpResult result = service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            assertThat(result.rsvp()).isSameAs(mine);
            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(result.wasWaitlisted()).isFalse();
        }

        @Test
        void guestAddedToAHeldYesAtCap_waitlistsTheParty() {
            OccurrenceRsvp mine = yes(CALLER_ID);
            yes(OTHER_ID);

            UpsertOccurrenceRsvpResult result = service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, "Alice"), caller());

            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(result.wasWaitlisted()).isTrue();
        }

        @Test
        void droppingAGuest_freesASlot_andPromotes() {
            OccurrenceRsvp mine = row(CALLER_ID, RsvpStatus.YES, RsvpSource.EXPLICIT, "Alice", null);
            OccurrenceRsvp queued = waitlisted(OTHER_ID, null);

            service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void userWriteOnDerivedRow_flipsToExplicit_andReplacesGuest() {
            OccurrenceRsvp mine = row(CALLER_ID, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, "Alice", null);

            service.upsertOccurrenceRsvp(answer(RsvpStatus.YES, null), caller());

            assertThat(mine.getSource()).isEqualTo(RsvpSource.EXPLICIT);
            assertThat(mine.getGuestName()).isNull();
        }
    }

    @Nested
    class Remove {

        @Test
        void absentRow_returnsNull_withoutWriting() {
            assertThat(service.removeOccurrenceRsvp(SERIES_ID, DATE, caller())).isNull();
            verify(rsvpRepository, never()).delete(any());
        }

        @Test
        void yesWithoutStanding_deletesAndPromotes_returningNull() {
            OccurrenceRsvp mine = yes(CALLER_ID);
            yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);

            assertThat(service.removeOccurrenceRsvp(SERIES_ID, DATE, caller())).isNull();

            verify(rsvpRepository).delete(mine);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void standingCoveringTheDate_revertsToTheDefault_asDerived() {
            OccurrenceRsvp mine = row(CALLER_ID, RsvpStatus.YES, RsvpSource.EXPLICIT, "Alice", null);
            yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);
            StandingRsvp standing = new StandingRsvp();
            standing.setDefaultStatus(RsvpStatus.NO);
            when(standingRsvpRepository.findBySeriesIdAndUserId(SERIES_ID, CALLER_ID))
                    .thenReturn(Optional.of(standing));

            OccurrenceRsvp result = service.removeOccurrenceRsvp(SERIES_ID, DATE, caller());

            assertThat(result).isSameAs(mine);
            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.NO);
            assertThat(mine.getSource()).isEqualTo(RsvpSource.STANDING_DERIVED);
            assertThat(mine.getGuestName()).isNull();
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(rsvpRepository, never()).delete(any());
        }

        @Test
        void standingYesCoveringAHeldYesWithGuest_keepsYes_andTheFreedGuestSlotPromotes() {
            OccurrenceRsvp mine = row(CALLER_ID, RsvpStatus.YES, RsvpSource.EXPLICIT, "Alice", null);
            OccurrenceRsvp queued = waitlisted(OTHER_ID, null);
            StandingRsvp standing = new StandingRsvp();
            standing.setDefaultStatus(RsvpStatus.YES);
            when(standingRsvpRepository.findBySeriesIdAndUserId(SERIES_ID, CALLER_ID))
                    .thenReturn(Optional.of(standing));

            assertThat(service.removeOccurrenceRsvp(SERIES_ID, DATE, caller())).isSameAs(mine);

            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.YES);
            assertThat(mine.getGuestName()).isNull();
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void standingYesWhileWaitlisted_staysWaitlisted() {
            yes(OTHER_ID);
            yes(THIRD_ID);
            OccurrenceRsvp mine = waitlisted(CALLER_ID, null);
            StandingRsvp standing = new StandingRsvp();
            standing.setDefaultStatus(RsvpStatus.YES);
            when(standingRsvpRepository.findBySeriesIdAndUserId(SERIES_ID, CALLER_ID))
                    .thenReturn(Optional.of(standing));

            assertThat(service.removeOccurrenceRsvp(SERIES_ID, DATE, caller())).isSameAs(mine);
            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(mine.getWaitlistedAt()).isEqualTo(T0);
        }

        @Test
        void standingStartingAfterTheDate_doesNotCover_soTheRowIsDeleted() {
            OccurrenceRsvp mine = yes(CALLER_ID);
            StandingRsvp standing = new StandingRsvp();
            standing.setDefaultStatus(RsvpStatus.YES);
            standing.setStartsFromDate(DATE.plusDays(1));
            when(standingRsvpRepository.findBySeriesIdAndUserId(SERIES_ID, CALLER_ID))
                    .thenReturn(Optional.of(standing));

            assertThat(service.removeOccurrenceRsvp(SERIES_ID, DATE, caller())).isNull();
            verify(rsvpRepository).delete(mine);
        }
    }

    @Nested
    class Withdraw {

        @Test
        void notMaterialized_isRejected() {
            assertThatThrownBy(() -> service.withdrawFromOccurrence(SERIES_ID, DATE, caller()))
                    .isInstanceOf(OccurrenceNotMaterializedException.class);
            verify(seriesAccess)
                    .lockAsActiveMemberOfActiveGroup(eq(SERIES_ID), eq(PlaygroundResourceAction.WITHDRAW_RSVP), any());
        }

        @Test
        void withdraw_archivedGroup_throwsGroupArchived_noRsvpOrRosterChange() {
            Game game = scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            singlesGame(game);
            OccurrenceRsvp mine = yes(CALLER_ID);
            when(seriesAccess.lockAsActiveMemberOfActiveGroup(eq(SERIES_ID), any(), any()))
                    .thenThrow(new GroupArchivedException(GROUP_ID));

            assertThatThrownBy(() -> service.withdrawFromOccurrence(SERIES_ID, DATE, caller()))
                    .isInstanceOf(GroupArchivedException.class);
            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(any(), any());
            verify(rsvpRepository, never()).save(any());
            verifyNoInteractions(gameParticipantService);
        }

        @Test
        void gameNoLongerScheduled_isRejected() {
            scheduledGame(Instant.parse("2026-05-18T22:00:00Z")).setGameStatus(GameStatus.CANCELLED);

            assertThatThrownBy(() -> service.withdrawFromOccurrence(SERIES_ID, DATE, caller()))
                    .isInstanceOf(GameNotScheduledException.class);
        }

        @Test
        void gameAlreadyStarted_isRejected_evenWhileScheduled() {
            scheduledGame(CLOCK.instant().minusSeconds(60));

            assertThatThrownBy(() -> service.withdrawFromOccurrence(SERIES_ID, DATE, caller()))
                    .isInstanceOf(OccurrenceAlreadyStartedException.class);
        }

        @Test
        void noYesOrWaitlistRow_isRejected() {
            scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            row(CALLER_ID, RsvpStatus.NO, RsvpSource.EXPLICIT, null, null);

            assertThatThrownBy(() -> service.withdrawFromOccurrence(SERIES_ID, DATE, caller()))
                    .isInstanceOf(OccurrenceRsvpNotFoundException.class);
        }

        @Test
        void endedSeries_isStillWithdrawable() {
            series.setStatus(GameSeriesStatus.ENDED);
            Game game = scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            teamGame(game);
            when(gameParticipantService.getTeamInstancesByGameId(eq(GAME_ID), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(), _ -> ScrollPosition.keyset(), false));
            yes(CALLER_ID);

            assertThat(service.withdrawFromOccurrence(SERIES_ID, DATE, caller())
                            .rsvp()
                            .getStatus())
                    .isEqualTo(RsvpStatus.NO);
        }

        @Test
        void singlesGame_swapsTheWholeParty_promotedPartyAddedAsSystemWithExplicitAttribution() {
            Game game = scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            singlesGame(game);
            OccurrenceRsvp mine = row(CALLER_ID, RsvpStatus.YES, RsvpSource.STANDING_DERIVED, "Alice", null);
            mine.setPromotedGuestParticipantId(4242L);
            OccurrenceRsvp queued = waitlisted(OTHER_ID, "Bob");
            IndividualParticipant myParticipant = new IndividualParticipant();
            myParticipant.setId(11L);
            when(individualParticipantRepository.findByGame_IdAndUserId(GAME_ID, CALLER_ID))
                    .thenReturn(Optional.of(myParticipant));
            IndividualParticipant bobsParticipant = new IndividualParticipant();
            bobsParticipant.setId(5151L);
            when(gameParticipantService.createGuestParticipant(
                            lockOf(game), eq("Bob"), eq(OTHER_ID), eq(GuestSource.RSVP), any()))
                    .thenReturn(bobsParticipant);

            WithdrawalResult result = service.withdrawFromOccurrence(SERIES_ID, DATE, caller());

            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.NO);
            assertThat(mine.getSource()).isEqualTo(RsvpSource.EXPLICIT);
            assertThat(mine.getGuestName()).isEqualTo("Alice");
            assertThat(mine.getPromotedGuestParticipantId()).isNull();
            verify(gameParticipantService).deleteIndividualParticipant(eq(11L), argThat(p -> CALLER_ID.equals(p.id())));
            verify(gameParticipantService)
                    .deleteIndividualParticipant(eq(4242L), argThat(OccurrenceRsvpServiceImplTest::isSystem));

            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(gameParticipantService)
                    .createIndividualParticipant(
                            lockOf(game), eq(OTHER_ID), argThat(OccurrenceRsvpServiceImplTest::isSystem));
            verify(gameParticipantService)
                    .createGuestParticipant(
                            lockOf(game),
                            eq("Bob"),
                            eq(OTHER_ID),
                            eq(GuestSource.RSVP),
                            argThat(OccurrenceRsvpServiceImplTest::isSystem));
            assertThat(queued.getPromotedGuestParticipantId()).isEqualTo(5151L);
            assertThat(result.promotedUserId()).isEqualTo(OTHER_ID);
            verify(eventPublisher)
                    .publishEvent(sameEventAs(new WaitlistPromotedEvent(SERIES_ID, DATE, OTHER_ID, GAME_ID)));
        }

        @Test
        void singlesGame_promotedUserAlreadyAParticipant_isNotAddedTwice_andMissingCallerRowIsNoOp() {
            Game game = scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            singlesGame(game);
            yes(CALLER_ID);
            waitlisted(OTHER_ID, null);
            when(individualParticipantRepository.findByGame_IdAndUserId(GAME_ID, CALLER_ID))
                    .thenReturn(Optional.empty());
            when(individualParticipantRepository.findByGame_IdAndUserId(GAME_ID, OTHER_ID))
                    .thenReturn(Optional.of(new IndividualParticipant()));

            service.withdrawFromOccurrence(SERIES_ID, DATE, caller());

            verify(gameParticipantService, never()).deleteIndividualParticipant(any(), any());
            verify(gameParticipantService, never()).createIndividualParticipant(any(), any(), any());
        }

        @Test
        void teamGame_noParticipantWrites_callerLeavesTheirTeam() {
            Game game = scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            teamGame(game);
            yes(CALLER_ID);
            OccurrenceRsvp queued = waitlisted(OTHER_ID, null);
            TeamInstance mine = new TeamInstance();
            mine.setId(41L);
            TeamInstance other = new TeamInstance();
            other.setId(42L);
            when(gameParticipantService.getTeamInstancesByGameId(eq(GAME_ID), any(Scrollable.class), any()))
                    .thenReturn(Window.from(List.of(mine, other), _ -> ScrollPosition.keyset(), false));
            PlaygroundUser me = new PlaygroundUser();
            me.setId(CALLER_ID);
            PlaygroundUser someoneElse = new PlaygroundUser();
            someoneElse.setId(OTHER_ID);
            when(gameParticipantService.getRosterInTeamInstances(eq(Set.of(41L, 42L)), any()))
                    .thenReturn(Map.of(41L, List.of(me), 42L, List.of(someoneElse)));

            service.withdrawFromOccurrence(SERIES_ID, DATE, caller());

            verify(gameParticipantService)
                    .removeUserFromTeamInstance(eq(41L), eq(CALLER_ID), argThat(p -> CALLER_ID.equals(p.id())));
            verify(gameParticipantService, never()).removeUserFromTeamInstance(eq(42L), anyLong(), any());
            verify(gameParticipantService, never()).deleteIndividualParticipant(any(), any());
            verify(gameParticipantService, never()).createIndividualParticipant(any(), any(), any());
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void waitlistedCaller_becomesNo_withoutPromotion() {
            Game game = scheduledGame(Instant.parse("2026-05-18T22:00:00Z"));
            singlesGame(game);
            yes(OTHER_ID);
            yes(THIRD_ID);
            OccurrenceRsvp mine = waitlisted(CALLER_ID, null);
            OccurrenceRsvp behind = waitlisted(10L, null);

            WithdrawalResult result = service.withdrawFromOccurrence(SERIES_ID, DATE, caller());

            assertThat(mine.getStatus()).isEqualTo(RsvpStatus.NO);
            assertThat(behind.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
            assertThat(result.promotedUserId()).isNull();
        }
    }

    @Nested
    class Hooks {

        @Test
        void tombstone_isABulkUpdateWithNoRowRead() {
            service.tombstoneOccurrence(series, DATE);

            verify(rsvpRepository).tombstone(SERIES_ID, DATE, CLOCK.instant());
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(any(), any());
        }

        @Test
        void untombstone_restoresThenDrainsTheWaitlist() {
            yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);

            service.untombstoneOccurrence(series, DATE);

            InOrder order = inOrder(rsvpRepository);
            order.verify(rsvpRepository).untombstone(SERIES_ID, DATE);
            order.verify(rsvpRepository).findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void untombstone_onAStartedOccurrence_restoresWithoutPromoting() {
            service.untombstoneOccurrence(series, STARTED);

            verify(rsvpRepository).untombstone(SERIES_ID, STARTED);
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(any(), any());
            verify(eventPublisher, never()).publishEvent(any());
        }

        @Test
        void untombstone_onAnOccurrenceNotYetStartedInTheZoneOfTheSeries_drainsTheWaitlist() {
            series.setTimeZone("Pacific/Honolulu");
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);

            service.untombstoneOccurrence(series, STARTED);

            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }

        @Test
        void capRaise_skipsAStartedOccurrence() {
            series.setMaxParticipants(5);
            OccurrenceRsvp startedQueue = row(THIRD_ID, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, null, T0);
            startedQueue.setLocalOccurrenceDate(STARTED);
            when(rsvpRepository
                            .findBySeriesIdAndStatusAndResolvedToGameIdIsNullAndTombstonedAtIsNullAndLocalOccurrenceDateGreaterThanEqual(
                                    SERIES_ID, RsvpStatus.WAITLIST, STARTED))
                    .thenReturn(List.of(startedQueue));

            service.promoteUpToCapForFutureOccurrences(series);

            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(any(), any());
            assertThat(startedQueue.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
        }

        @Test
        void capRaise_drainsEveryFutureWaitlistedDate() {
            series.setMaxParticipants(5);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);
            OccurrenceRsvp nextWeek = row(OTHER_ID, RsvpStatus.WAITLIST, RsvpSource.EXPLICIT, null, T0);
            nextWeek.setLocalOccurrenceDate(DATE.plusWeeks(1));
            when(rsvpRepository
                            .findBySeriesIdAndStatusAndResolvedToGameIdIsNullAndTombstonedAtIsNullAndLocalOccurrenceDateGreaterThanEqual(
                                    SERIES_ID, RsvpStatus.WAITLIST, LocalDate.of(2026, 5, 11)))
                    .thenReturn(List.of(queued, nextWeek));

            service.promoteUpToCapForFutureOccurrences(series);

            verify(rsvpRepository).findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE);
            verify(rsvpRepository).findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE.plusWeeks(1));
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
        }
    }

    @Nested
    class Departure {

        @Test
        void noSeries_doesNothing() {
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of());

            service.dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID);

            verify(standingRsvpRepository, never()).deleteAll(any());
            verify(rsvpRepository, never()).delete(any());
        }

        @Test
        void dropRsvpsForDepartedMember_locksTheGroupBeforeTheSeries() {
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of());

            service.dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID);

            InOrder order = inOrder(ownerArchiveGate, gameSeriesRepository);
            order.verify(ownerArchiveGate).lockArchived(OwnerType.GROUP, GROUP_ID);
            order.verify(gameSeriesRepository).findByGroupIdOrderByIdAsc(GROUP_ID);
        }

        @Test
        void dropRsvpsForDepartedMember_archivedGroup_doesNotRefuse() {
            when(ownerArchiveGate.lockArchived(OwnerType.GROUP, GROUP_ID)).thenReturn(true);
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of());

            assertThatCode(() -> service.dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID))
                    .doesNotThrowAnyException();
            verify(ownerArchiveGate).lockArchived(OwnerType.GROUP, GROUP_ID);
            verify(ownerArchiveGate, never()).requireNotArchived(any(), any());
            verify(gameSeriesRepository).findByGroupIdOrderByIdAsc(GROUP_ID);
        }

        @Test
        void dropsStandingAndUnresolvedRows_promotingFromLiveYes_andWithdrawsFromFutureScheduledGames() {
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of(series));
            StandingRsvp standing = new StandingRsvp();
            when(standingRsvpRepository.findBySeriesIdInAndUserId(Set.of(SERIES_ID), CALLER_ID))
                    .thenReturn(List.of(standing));

            OccurrenceRsvp liveYes = yes(CALLER_ID);
            yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);
            // The re-lock after the delete auto-flushes it, so the DB no longer returns the row.
            when(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE))
                    .thenAnswer(_ -> new ArrayList<>(
                            rows.stream().filter(r -> r != liveYes).toList()));
            OccurrenceRsvp tombstonedYes = new OccurrenceRsvp();
            tombstonedYes.setId(nextId++);
            tombstonedYes.setSeriesId(SERIES_ID);
            tombstonedYes.setLocalOccurrenceDate(DATE.plusWeeks(1));
            tombstonedYes.setUserId(CALLER_ID);
            tombstonedYes.changeStatus(RsvpStatus.YES, null);
            tombstonedYes.setTombstonedAt(T0);
            when(rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(Set.of(SERIES_ID), CALLER_ID))
                    .thenReturn(List.of(liveYes, tombstonedYes));

            OccurrenceRsvp frozenOnFutureGame = new OccurrenceRsvp();
            frozenOnFutureGame.setId(nextId++);
            frozenOnFutureGame.setSeriesId(SERIES_ID);
            frozenOnFutureGame.setLocalOccurrenceDate(DATE.plusWeeks(2));
            frozenOnFutureGame.setUserId(CALLER_ID);
            frozenOnFutureGame.changeStatus(RsvpStatus.YES, null);
            frozenOnFutureGame.setResolvedToGameId(GAME_ID);
            OccurrenceRsvp frozenOnPlayedGame = new OccurrenceRsvp();
            frozenOnPlayedGame.setId(nextId++);
            frozenOnPlayedGame.setSeriesId(SERIES_ID);
            frozenOnPlayedGame.setLocalOccurrenceDate(STARTED);
            frozenOnPlayedGame.setUserId(CALLER_ID);
            frozenOnPlayedGame.changeStatus(RsvpStatus.YES, null);
            frozenOnPlayedGame.setResolvedToGameId(901L);
            when(rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(Set.of(SERIES_ID), CALLER_ID))
                    .thenReturn(List.of(frozenOnFutureGame, frozenOnPlayedGame));
            Game future = new Game();
            future.setId(GAME_ID);
            future.setGameStatus(GameStatus.SCHEDULED);
            future.setStartDate(Instant.parse("2026-06-01T22:00:00Z"));
            singlesGame(future);
            Game played = new Game();
            played.setId(901L);
            played.setGameStatus(GameStatus.SCHEDULED);
            played.setStartDate(Instant.parse("2026-05-11T22:00:00Z"));
            when(rsvpRepository.findOpenGameIdsOfYesOrWaitlist(eq(Set.of(SERIES_ID)), eq(CALLER_ID), any()))
                    .thenReturn(Set.of(GAME_ID, 901L));
            when(gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID, 901L)))
                    .thenReturn(List.of(future, played));
            when(rsvpRepository.findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE.plusWeeks(2)))
                    .thenReturn(new ArrayList<>(List.of(frozenOnFutureGame)));
            IndividualParticipant myParticipant = new IndividualParticipant();
            myParticipant.setId(11L);
            when(individualParticipantRepository.findByGame_IdAndUserId(GAME_ID, CALLER_ID))
                    .thenReturn(Optional.of(myParticipant));

            service.dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID);

            verify(standingRsvpRepository).deleteAll(List.of(standing));
            verify(rsvpRepository).delete(liveYes);
            verify(rsvpRepository).delete(tombstonedYes);
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(SERIES_ID, DATE.plusWeeks(1));
            assertThat(frozenOnFutureGame.getStatus()).isEqualTo(RsvpStatus.NO);
            verify(gameParticipantService)
                    .deleteIndividualParticipant(eq(11L), argThat(OccurrenceRsvpServiceImplTest::isSystem));
            assertThat(frozenOnPlayedGame.getStatus()).isEqualTo(RsvpStatus.YES);
            verify(gameMetadataService, never()).getGameMetadata(played);
            InOrder order = inOrder(gameRepository, individualParticipantRepository, rsvpRepository);
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID, 901L));
            order.verify(individualParticipantRepository).findWithLockByGame_IdInOrderByIdAsc(Set.of(GAME_ID));
            order.verify(rsvpRepository)
                    .findBySeriesIdInAndUserIdAndResolvedToGameIdIsNotNull(Set.of(SERIES_ID), CALLER_ID);
            order.verify(rsvpRepository)
                    .findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(Set.of(SERIES_ID), CALLER_ID);
        }

        @Test
        void gameStartedSinceTheRead_isLeftAlone_andAnswersWithoutAGameAreStillDropped() {
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of(series));
            Game started = new Game();
            started.setId(GAME_ID);
            started.setGameStatus(GameStatus.SCHEDULED);
            started.setStartDate(Instant.parse("2026-05-11T22:00:00Z"));
            when(rsvpRepository.findOpenGameIdsOfYesOrWaitlist(eq(Set.of(SERIES_ID)), eq(CALLER_ID), any()))
                    .thenReturn(Set.of(GAME_ID));
            when(gameRepository.findWithLockByIdInOrderByIdAsc(Set.of(GAME_ID))).thenReturn(List.of(started));
            OccurrenceRsvp withoutGame = yes(CALLER_ID);
            when(rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(Set.of(SERIES_ID), CALLER_ID))
                    .thenReturn(List.of(withoutGame));

            service.dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID);

            verifyNoInteractions(gameParticipantService);
            verify(rsvpRepository).delete(withoutGame);
        }

        @Test
        void endedSeries_dropsTheAnswerWithoutAGame_andPromotesNobodyForADateThatHasNoGame() {
            series.setStatus(GameSeriesStatus.ENDED);
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of(series));
            OccurrenceRsvp withoutGame = yes(CALLER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);
            when(rsvpRepository.findBySeriesIdInAndUserIdAndResolvedToGameIdIsNull(Set.of(SERIES_ID), CALLER_ID))
                    .thenReturn(List.of(withoutGame));

            service.dropRsvpsForDepartedMember(GROUP_ID, CALLER_ID);

            verify(rsvpRepository).delete(withoutGame);
            verify(rsvpRepository, never()).findBySeriesIdAndLocalOccurrenceDateForUpdate(any(), any());
            assertThat(queued.getStatus()).isEqualTo(RsvpStatus.WAITLIST);
        }
    }

    @Nested
    class Reads {

        @Test
        void findForOccurrences_bucketsRequestedPairs_sortedForDisplay_emptyForMissing() {
            SeriesDate requested = new SeriesDate(SERIES_ID, DATE);
            SeriesDate empty = new SeriesDate(SERIES_ID, DATE.plusWeeks(1));
            OccurrenceRsvp answeredLater = yes(OTHER_ID);
            OccurrenceRsvp queued = waitlisted(THIRD_ID, null);
            OccurrenceRsvp answeredFirst = yes(CALLER_ID);
            OccurrenceRsvp crossProduct = row(10L, RsvpStatus.YES, RsvpSource.EXPLICIT, null, null);
            crossProduct.setLocalOccurrenceDate(DATE.plusWeeks(3));
            when(rsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndTombstonedAtIsNull(any(), any()))
                    .thenReturn(List.of(answeredLater, queued, answeredFirst, crossProduct));

            Map<SeriesDate, List<OccurrenceRsvp>> result = service.findForOccurrences(List.of(requested, empty));

            assertThat(result.get(requested)).containsExactly(answeredLater, answeredFirst, queued);
            assertThat(result.get(empty)).isEmpty();
        }

        @Test
        void findMine_anonymous_isEmptyWithoutQuerying() {
            assertThat(service.findMineForOccurrences(List.of(new SeriesDate(SERIES_ID, DATE)), null))
                    .isEmpty();
            verify(rsvpRepository, never())
                    .findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(any(), any(), any());
        }

        @Test
        void findMine_keysByRequestedPair() {
            SeriesDate requested = new SeriesDate(SERIES_ID, DATE);
            OccurrenceRsvp mine = yes(CALLER_ID);
            when(rsvpRepository.findBySeriesIdInAndLocalOccurrenceDateInAndUserIdAndTombstonedAtIsNull(
                            Set.of(SERIES_ID), Set.of(DATE), CALLER_ID))
                    .thenReturn(List.of(mine));

            assertThat(service.findMineForOccurrences(List.of(requested), caller()))
                    .containsEntry(requested, mine);
        }
    }
}
