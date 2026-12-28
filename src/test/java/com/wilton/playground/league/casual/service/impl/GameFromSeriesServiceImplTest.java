package com.wilton.playground.league.casual.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.locked;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GuestSource;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.domain.OccurrenceRsvp;
import com.wilton.playground.league.casual.domain.RsvpStatus;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.OccurrenceRsvpRepository;
import com.wilton.playground.league.casual.rrule.RruleValidator;
import com.wilton.playground.league.casual.rrule.SeriesOccurrenceCalculator;
import com.wilton.playground.league.casual.rrule.WeeklyRruleExpander;
import com.wilton.playground.league.casual.service.dto.MaterializationResult;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GameSeriesNotFoundException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.InvalidOccurrenceDateException;
import com.wilton.playground.league.exception.OccurrenceOutsideMaterializationWindowException;
import com.wilton.playground.league.exception.OccurrenceSkippedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameFromSeriesServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final Long GAME_ID = 900L;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-12T02:00:00Z"), ZoneOffset.UTC);

    private static final LocalDate TODAY_NY = LocalDate.of(2026, 5, 11);

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GroupMembershipRepository membershipRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private GameService gameService;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameParticipantService gameParticipantService;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private OccurrenceRsvpRepository occurrenceRsvpRepository;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    private GameFromSeriesServiceImpl service;
    private GameSeries series;
    private LockedGame lockedGame;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameFromSeriesServiceImpl(
                new SeriesAccess(gameSeriesRepository, permissionContext, membershipRepository, ownerArchiveGate),
                new SeriesTimeZones(groupRepository, mock(PlaceTimeZones.class)),
                new SeriesOccurrenceCalculator(new RruleValidator(), new WeeklyRruleExpander()),
                gameService,
                gameWriteGate,
                gameParticipantService,
                gameRepository,
                occurrenceRsvpRepository,
                CLOCK);

        series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setName("Monday Singles");
        series.setRrule("FREQ=WEEKLY;BYDAY=MO");
        series.setDtstart(LocalDateTime.parse("2026-04-20T18:00"));
        series.setDurationMinutes(90);
        series.setSportType(SportType.TENNIS);
        series.setGameDefaults(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
        series.setStatus(GameSeriesStatus.ACTIVE);
        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.of(GROUP_ID));
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));

        Group group = new Group();
        group.setId(GROUP_ID);
        group.setStatus(GroupStatus.ACTIVE);
        group.setTimezone("America/New_York");
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));

        when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.MATERIALIZE)))
                .thenReturn(true);
        when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(eq(SERIES_ID), any()))
                .thenReturn(Optional.empty());
        Game game = new Game();
        game.setId(GAME_ID);
        lockedGame = locked(game);
        when(gameService.createGame(any(CreateGameRequest.class), any())).thenReturn(game);
        when(gameWriteGate.lockForWrite(GAME_ID)).thenReturn(Optional.of(lockedGame));
        when(occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                        eq(SERIES_ID), any(), eq(RsvpStatus.YES)))
                .thenReturn(List.of());
    }

    private static PlaygroundPrincipal principal() {
        return TestConstants.principal(CALLER_ID);
    }

    private static OccurrenceRsvp yes(Long userId, String guestName) {
        OccurrenceRsvp rsvp = new OccurrenceRsvp();
        rsvp.setSeriesId(SERIES_ID);
        rsvp.setLocalOccurrenceDate(TODAY_NY);
        rsvp.setUserId(userId);
        rsvp.changeStatus(RsvpStatus.YES, CLOCK.instant());
        rsvp.setGuestName(guestName);
        return rsvp;
    }

    @Nested
    class CreatesGame {

        @Test
        void buildsCreateGameRequestFromSeries() {
            MaterializationResult result = service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            assertThat(result.created()).isTrue();
            assertThat(result.game().getId()).isEqualTo(GAME_ID);
            ArgumentCaptor<CreateGameRequest> request = ArgumentCaptor.forClass(CreateGameRequest.class);
            verify(gameService).createGame(request.capture(), eq(principal()));
            CreateGameRequest r = request.getValue();
            assertThat(r.getLocalStart()).isEqualTo(LocalDateTime.parse("2026-05-11T18:00"));
            assertThat(r.getTimeZone()).isEqualTo("America/New_York");
            assertThat(r.getDuration()).isEqualTo(Duration.ofMinutes(90));
            assertThat(r.getMetadata().sportType()).isEqualTo(SportType.TENNIS);
            assertThat(r.getGroupId()).isEqualTo(GROUP_ID);
            assertThat(r.getSourceSeriesId()).isEqualTo(SERIES_ID);
            assertThat(r.getSourceOccurrenceDate()).isEqualTo(TODAY_NY);
            assertThat(r.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
            assertThat(r.getPlace()).isNull();
            assertThat(r.getLeagueId()).isNull();
            assertThat(r.getMetadata()).isEqualTo(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
        }

        @Test
        void aSeriesWithAPlaceAndAZoneOfItsOwn_givesBothToTheGame() {
            Place place = new Place("Beach Hall", null, null, "Court 1");
            series.setPlace(place);
            series.setTimeZone("America/Los_Angeles");

            service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            ArgumentCaptor<CreateGameRequest> request = ArgumentCaptor.forClass(CreateGameRequest.class);
            verify(gameService).createGame(request.capture(), any());
            assertThat(request.getValue().getPlace()).isEqualTo(place);
            assertThat(request.getValue().getTimeZone()).isEqualTo("America/Los_Angeles");
        }

        @Test
        void seriesStartedInSummer_keepsItsClockTimeInWinter() {
            Clock december = Clock.fixed(Instant.parse("2026-12-07T15:00:00Z"), ZoneOffset.UTC);
            service = new GameFromSeriesServiceImpl(
                    new SeriesAccess(gameSeriesRepository, permissionContext, membershipRepository, ownerArchiveGate),
                    new SeriesTimeZones(groupRepository, mock(PlaceTimeZones.class)),
                    new SeriesOccurrenceCalculator(new RruleValidator(), new WeeklyRruleExpander()),
                    gameService,
                    gameWriteGate,
                    gameParticipantService,
                    gameRepository,
                    occurrenceRsvpRepository,
                    december);

            service.createGameFromSeriesOccurrence(SERIES_ID, LocalDate.of(2026, 12, 7), principal());

            ArgumentCaptor<CreateGameRequest> request = ArgumentCaptor.forClass(CreateGameRequest.class);
            verify(gameService).createGame(request.capture(), any());
            assertThat(request.getValue().getLocalStart()).isEqualTo(LocalDateTime.parse("2026-12-07T18:00"));
        }

        @Test
        void individualSeries_promotesYesRsvpsAndTheirGuests_recordingTheGuestParticipant() {
            OccurrenceRsvp withGuest = yes(20L, "Dave");
            when(occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                            SERIES_ID, TODAY_NY, RsvpStatus.YES))
                    .thenReturn(List.of(withGuest, yes(21L, null)));
            IndividualParticipant guestParticipant = new IndividualParticipant();
            guestParticipant.setId(4242L);
            when(gameParticipantService.createGuestParticipant(lockedGame, "Dave", 20L, GuestSource.RSVP, principal()))
                    .thenReturn(guestParticipant);

            service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            InOrder order = inOrder(gameParticipantService);
            order.verify(gameParticipantService).createIndividualParticipant(lockedGame, 20L, principal());
            order.verify(gameParticipantService)
                    .createGuestParticipant(lockedGame, "Dave", 20L, GuestSource.RSVP, principal());
            order.verify(gameParticipantService).createIndividualParticipant(lockedGame, 21L, principal());
            order.verifyNoMoreInteractions();
            assertThat(withGuest.getPromotedGuestParticipantId()).isEqualTo(4242L);
            verify(occurrenceRsvpRepository).markResolvedToGame(SERIES_ID, TODAY_NY, GAME_ID);
        }

        @Test
        void answersOfDepartedMembers_areDeletedBeforeTheYesAnswersAreRead() {
            service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            InOrder order = inOrder(occurrenceRsvpRepository);
            order.verify(occurrenceRsvpRepository)
                    .deleteAnswersOfDepartedMembers(SERIES_ID, TODAY_NY, series.getGroupId());
            order.verify(occurrenceRsvpRepository)
                    .findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                            SERIES_ID, TODAY_NY, RsvpStatus.YES);
            order.verify(occurrenceRsvpRepository).markResolvedToGame(SERIES_ID, TODAY_NY, GAME_ID);
        }

        @Test
        void teamSeries_writesNoParticipantsButStillFreezesRsvps() {
            series.setSportType(SportType.BASKETBALL);
            series.setGameDefaults(new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4));
            when(occurrenceRsvpRepository.findBySeriesIdAndLocalOccurrenceDateAndStatusAndTombstonedAtIsNull(
                            SERIES_ID, TODAY_NY, RsvpStatus.YES))
                    .thenReturn(List.of(yes(20L, "Dave")));

            service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            verify(gameParticipantService, never()).createIndividualParticipant(any(), any(), any());
            verify(gameParticipantService, never()).createGuestParticipant(any(), anyString(), anyLong(), any(), any());
            verify(occurrenceRsvpRepository).deleteAnswersOfDepartedMembers(SERIES_ID, TODAY_NY, series.getGroupId());
            verify(occurrenceRsvpRepository).markResolvedToGame(SERIES_ID, TODAY_NY, GAME_ID);
        }
    }

    @Nested
    class Idempotency {

        @Test
        void existingGame_returnedWithCreatedFalseAndNoSideEffects() {
            Game existing = new Game();
            existing.setId(555L);
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, TODAY_NY))
                    .thenReturn(Optional.of(existing));

            MaterializationResult result = service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            assertThat(result.created()).isFalse();
            assertThat(result.game()).isSameAs(existing);
            verify(gameService, never()).createGame(any(), any());
            verify(gameParticipantService, never()).createIndividualParticipant(any(), any(), any());
            verify(occurrenceRsvpRepository, never()).markResolvedToGame(any(), any(), any());
        }

        @Test
        void authorizesOnAScalarRead_thenLocksTheSeriesRow() {
            service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal());

            InOrder order = inOrder(gameSeriesRepository, permissionContext);
            order.verify(gameSeriesRepository).findGroupIdById(SERIES_ID);
            order.verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.MATERIALIZE));
            order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
            // No managed entity before the lock: a load-then-lock would version-check (spec §3.5).
            verify(gameSeriesRepository, never()).findById(any());
        }
    }

    @Nested
    class Rejections {

        @Test
        void missingSeries_throwsNotFound() {
            when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
        }

        @Test
        void nonMember_throwsNotFound_beforeAnyLockOrStateLeak() {
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.MATERIALIZE)))
                    .thenReturn(false);
            series.setStatus(GameSeriesStatus.ENDED);

            assertThatThrownBy(() -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal()))
                    .isInstanceOf(GameSeriesNotFoundException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
            verify(gameService, never()).createGame(any(), any());
        }

        @Test
        void materialize_archivedGroup_throwsGroupArchived_noGameCreated() {
            doThrow(new GroupArchivedException(GROUP_ID))
                    .when(ownerArchiveGate)
                    .requireNotArchived(OwnerType.GROUP, GROUP_ID);

            assertThatThrownBy(() -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).findByIdForUpdate(any());
            verify(gameService, never()).createGame(any(), any());
            verify(gameParticipantService, never()).createIndividualParticipant(any(), any(), any());
            verify(occurrenceRsvpRepository, never()).markResolvedToGame(any(), any(), any());
        }

        @Test
        void endedSeries_throwsEnded() {
            series.setStatus(GameSeriesStatus.ENDED);

            assertThatThrownBy(() -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
        }

        @Test
        void skippedDate_throwsSkipped() {
            series.setSkipDates(new LocalDate[] {TODAY_NY});

            assertThatThrownBy(() -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal()))
                    .isInstanceOf(OccurrenceSkippedException.class);
            verify(gameService, never()).createGame(any(), any());
        }

        @Test
        void nonOccurrenceDate_throwsInvalidOccurrence() {
            assertThatThrownBy(
                            () -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY.plusDays(1), principal()))
                    .isInstanceOf(InvalidOccurrenceDateException.class);
        }

        @Test
        void dateBeyondCount_throwsInvalidOccurrence() {
            series.setRrule("FREQ=WEEKLY;BYDAY=MO;COUNT=2");

            assertThatThrownBy(() -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY, principal()))
                    .isInstanceOf(InvalidOccurrenceDateException.class);
        }

        @Test
        void moreThanSevenDaysAhead_throwsOutsideWindow() {
            assertThatThrownBy(
                            () -> service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY.plusDays(14), principal()))
                    .isInstanceOf(OccurrenceOutsideMaterializationWindowException.class);
        }

        @Test
        void moreThanSevenDaysAgo_throwsOutsideWindow() {
            assertThatThrownBy(() ->
                            service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY.minusDays(14), principal()))
                    .isInstanceOf(OccurrenceOutsideMaterializationWindowException.class);
        }

        @Test
        void exactlySevenDaysAgoInGroupTimezone_isInWindow_evenThoughEightDaysAgoInUtc() {
            MaterializationResult result =
                    service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY.minusDays(7), principal());

            assertThat(result.created()).isTrue();
        }

        @Test
        void exactlySevenDaysAhead_isInWindow() {
            MaterializationResult result =
                    service.createGameFromSeriesOccurrence(SERIES_ID, TODAY_NY.plusDays(7), principal());

            assertThat(result.created()).isTrue();
        }
    }
}
