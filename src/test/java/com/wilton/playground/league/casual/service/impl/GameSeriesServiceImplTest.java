package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSourceDateRow;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.SeriesGameCommands;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.service.SeriesGames;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.ReplacedGameSeries;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.exception.DateHasItsGameException;
import com.wilton.playground.league.exception.GameSeriesEndedException;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.GroupNotFoundException;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.graphql.data.ArgumentValue;

class GameSeriesServiceImplTest {

    private static final Long CALLER_ID = 7L;
    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final Long OLD_SERIES_ID = 200L;
    private static final UUID REQUEST_ID = UUID.fromString("6f1c2f5e-3d0a-4a58-9a53-0f3a5b8f7c11");
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 4, 21);
    private static final LocalDate TODAY_IN_NEW_YORK = LocalDate.of(2026, 5, 11);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-05-12T02:00:00Z"), ZoneOffset.UTC);

    private static final GameMetadataRequest BASKETBALL_DEFAULTS =
            new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4);
    private static final Place REC_CENTER = new Place("Rec Center", null, null, "Court 1");

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private LeaguePermissionContext permissionContext;

    @Mock
    private SeriesGames seriesGames;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private SeriesGameCommands seriesGameCommands;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private PlaceTimeZones placeTimeZones;

    private GameSeriesServiceImpl service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new GameSeriesServiceImpl(
                gameSeriesRepository,
                groupRepository,
                permissionContext,
                new SeriesAccess(gameSeriesRepository, permissionContext, ownerArchiveGate),
                new SeriesTimeZones(groupRepository, placeTimeZones),
                seriesGames,
                gameRepository,
                seriesGameCommands,
                ownerArchiveGate,
                CLOCK);
        Group group = new Group();
        group.setId(GROUP_ID);
        group.setTimezone("America/New_York");
        when(groupRepository.existsById(GROUP_ID)).thenReturn(true);
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(gameSeriesRepository.save(any(GameSeries.class))).thenAnswer(inv -> inv.getArgument(0));
        when(gameSeriesRepository.saveAndFlush(any(GameSeries.class))).thenAnswer(inv -> {
            GameSeries saved = inv.getArgument(0);
            saved.setId(SERIES_ID);
            return saved;
        });
        when(permissionContext.isAllowed(any(), any(), any())).thenReturn(true);
    }

    private void callerIsPlainMember() {
        when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);
        when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                .thenReturn(true);
    }

    private void callerIsNonMember() {
        when(permissionContext.isAllowed(any(), any(), any())).thenReturn(false);
    }

    private static GameSeries series() {
        GameSeries series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setName("Tuesday Run");
        series.setEveryWeeks(1);
        series.setDays(new DayOfWeek[] {DayOfWeek.TUESDAY});
        series.setFirstDay(FIRST_DAY);
        series.setStartTime(LocalTime.of(19, 0));
        series.setDurationMinutes(90);
        series.setSportType(SportType.BASKETBALL);
        series.setGameDefaults(BASKETBALL_DEFAULTS);
        return series;
    }

    private void stubSeries(GameSeries series) {
        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.of(series.getGroupId()));
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));
    }

    private static PlaygroundPrincipal principal() {
        return TestConstants.principal(CALLER_ID);
    }

    private static CreateGameSeriesRequest createRequest(List<DayOfWeek> days, LocalDate lastDay) {
        return new CreateGameSeriesRequest(
                REQUEST_ID,
                GROUP_ID,
                "Tuesday Run",
                1,
                days,
                FIRST_DAY,
                lastDay,
                LocalTime.of(19, 0),
                90,
                12,
                REC_CENTER,
                BASKETBALL_DEFAULTS,
                null);
    }

    private static CreateGameSeriesRequest validCreateRequest() {
        return createRequest(List.of(DayOfWeek.TUESDAY), null);
    }

    private static UpdateGameSeriesRequest update(String name, GameMetadataRequest defaults) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                name == null ? ArgumentValue.omitted() : ArgumentValue.ofNullable(name),
                null,
                null,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                defaults);
    }

    private static UpdateGameSeriesRequest placeUpdate(Place place, String court) {
        return new UpdateGameSeriesRequest(
                SERIES_ID,
                ArgumentValue.omitted(),
                null,
                null,
                ArgumentValue.omitted(),
                ArgumentValue.ofNullable(place),
                ArgumentValue.ofNullable(court),
                null);
    }

    private void groupIsArchived() {
        doThrow(new GroupArchivedException(GROUP_ID))
                .when(ownerArchiveGate)
                .requireNotArchived(OwnerType.GROUP, GROUP_ID);
    }

    @Nested
    class CreateGameSeries {

        @Test
        void savesTheSeries_withItsDaysOnceAndInOrder_andThenMakesItsGames() {
            GameSeries result = service.createGameSeries(
                    createRequest(
                            List.of(DayOfWeek.THURSDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), FIRST_DAY.plusDays(30)),
                    principal());

            assertThat(result.getRequestId()).isEqualTo(REQUEST_ID);
            assertThat(result.getGroupId()).isEqualTo(GROUP_ID);
            assertThat(result.getEveryWeeks()).isEqualTo(1);
            assertThat(result.getDays()).containsExactly(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY);
            assertThat(result.getFirstDay()).isEqualTo(FIRST_DAY);
            assertThat(result.getLastDay()).isEqualTo(FIRST_DAY.plusDays(30));
            assertThat(result.getStartTime()).isEqualTo(LocalTime.of(19, 0));
            assertThat(result.getDurationMinutes()).isEqualTo(90);
            assertThat(result.getPlaces()).isEqualTo(12);
            assertThat(result.getPlace()).isEqualTo(REC_CENTER);
            assertThat(result.getSportType()).isEqualTo(SportType.BASKETBALL);
            assertThat(result.getGameDefaults()).isEqualTo(BASKETBALL_DEFAULTS);
            assertThat(result.getSkipDates()).isEmpty();
            InOrder order = inOrder(gameSeriesRepository, seriesGames);
            order.verify(gameSeriesRepository).saveAndFlush(result);
            order.verify(seriesGames).makeAhead(SERIES_ID);
        }

        @Test
        void authorizesCreateOnGameSeriesResourceCarryingTheGroup() {
            service.createGameSeries(validCreateRequest(), principal());

            ArgumentCaptor<PermissionResource> resource = ArgumentCaptor.forClass(PermissionResource.class);
            verify(permissionContext).isAllowed(any(), resource.capture(), eq(PlaygroundResourceAction.CREATE));
            assertThat(resource.getValue().getKind()).isEqualTo(ResourceKinds.GAME_SERIES);
            assertThat(communityIdOf(resource.getValue())).isEqualTo(GROUP_ID.toString());
        }

        @Test
        void theSameRequestAgain_returnsTheFirstSeries_alsoInAnArchivedGroup() {
            GameSeries first = series();
            when(gameSeriesRepository.findByGroupIdAndRequestId(GROUP_ID, REQUEST_ID))
                    .thenReturn(Optional.of(first));
            groupIsArchived();

            assertThat(service.createGameSeries(validCreateRequest(), principal()))
                    .isSameAs(first);
            verify(gameSeriesRepository, never()).saveAndFlush(any());
            verifyNoInteractions(seriesGames);
        }

        @Test
        void missingGroup_throwsGroupNotFound() {
            when(groupRepository.existsById(GROUP_ID)).thenReturn(false);

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupNotFoundException.class);
        }

        @Test
        void nonMember_throwsGroupNotFound_beforeTheGroupIsLocked() {
            groupIsArchived();
            callerIsNonMember();

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupNotFoundException.class);
            verifyNoInteractions(ownerArchiveGate);
        }

        @Test
        void memberWithoutAdmin_throwsInsufficientGroupRole() {
            callerIsPlainMember();

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(InsufficientGroupRoleException.class);
            verify(gameSeriesRepository, never()).saveAndFlush(any());
        }

        @Test
        void archivedGroup_throwsGroupArchived() {
            groupIsArchived();

            assertThatThrownBy(() -> service.createGameSeries(validCreateRequest(), principal()))
                    .isInstanceOf(GroupArchivedException.class);
            verify(gameSeriesRepository, never()).saveAndFlush(any());
        }

        @Test
        void aLastDayBeforeTheFirst_isNotAccepted_andTheFirstDayItselfIs() {
            assertThatThrownBy(() -> service.createGameSeries(
                            createRequest(List.of(DayOfWeek.TUESDAY), FIRST_DAY.minusDays(1)), principal()))
                    .isInstanceOf(InputNotAcceptedException.class);
            verify(gameSeriesRepository, never()).saveAndFlush(any());

            service.createGameSeries(createRequest(List.of(DayOfWeek.TUESDAY), FIRST_DAY), principal());
            verify(gameSeriesRepository).saveAndFlush(any());
        }

        @Test
        void insteadOfAnother_takesItsSkippedDatesAfterItsLastDay_alsoThoseOnADayItHasNoGame() {
            LocalDate lastDay = LocalDate.of(2026, 5, 12);
            LocalDate aWeekLater = lastDay.plusWeeks(1);
            LocalDate twoYearsLater = lastDay.plusWeeks(104);
            GameSeries old = series();
            old.setId(OLD_SERIES_ID);
            old.setSkipDates(new LocalDate[] {lastDay.minusWeeks(1), lastDay, aWeekLater, twoYearsLater});
            when(gameSeriesRepository.findGroupIdById(OLD_SERIES_ID)).thenReturn(Optional.of(GROUP_ID));
            when(gameSeriesRepository.findByIdForUpdate(OLD_SERIES_ID)).thenReturn(Optional.of(old));

            GameSeries result = service.createGameSeries(
                    onThursdaysInsteadOf(OLD_SERIES_ID, lastDay, lastDay.plusDays(1)), principal());

            assertThat(result.getSkipDates()).containsExactly(aWeekLater, twoYearsLater);
            assertThat(old.getSkipDates()).containsExactly(lastDay.minusWeeks(1), lastDay, aWeekLater, twoYearsLater);
        }

        @Test
        void startingBeforeTheOldOneEnds_takesItsSkippedDatesFromTheFirstDayOn() {
            LocalDate firstDay = LocalDate.of(2026, 5, 14);
            LocalDate lastDay = firstDay.plusWeeks(2);
            GameSeries old = series();
            old.setId(OLD_SERIES_ID);
            old.setSkipDates(new LocalDate[] {firstDay.minusDays(1), firstDay, lastDay, lastDay.plusWeeks(1)});
            when(gameSeriesRepository.findGroupIdById(OLD_SERIES_ID)).thenReturn(Optional.of(GROUP_ID));
            when(gameSeriesRepository.findByIdForUpdate(OLD_SERIES_ID)).thenReturn(Optional.of(old));

            GameSeries result =
                    service.createGameSeries(onThursdaysInsteadOf(OLD_SERIES_ID, lastDay, firstDay), principal());

            assertThat(result.getSkipDates()).containsExactly(firstDay, lastDay, lastDay.plusWeeks(1));
        }

        private static CreateGameSeriesRequest onThursdaysInsteadOf(
                Long seriesId, LocalDate lastDay, LocalDate firstDay) {
            return new CreateGameSeriesRequest(
                    REQUEST_ID,
                    GROUP_ID,
                    "Thursday Run",
                    1,
                    List.of(DayOfWeek.THURSDAY),
                    firstDay,
                    null,
                    LocalTime.of(19, 0),
                    90,
                    12,
                    REC_CENTER,
                    BASKETBALL_DEFAULTS,
                    new ReplacedGameSeries(seriesId, lastDay));
        }
    }

    @Nested
    class UpdateGameSeries {

        @Test
        void changesOnlyWhatIsSent_andThenMakesTheMissingGames() {
            GameSeries existing = series();
            existing.setPlaces(4);
            stubSeries(existing);

            GameSeries result = service.updateGameSeries(update("Renamed", null), principal());

            assertThat(result.getName()).isEqualTo("Renamed");
            assertThat(result.getPlaces()).isEqualTo(4);
            assertThat(result.getStartTime()).isEqualTo(LocalTime.of(19, 0));
            assertThat(result.getDurationMinutes()).isEqualTo(90);
            assertThat(result.getGameDefaults()).isEqualTo(BASKETBALL_DEFAULTS);
            InOrder order = inOrder(gameSeriesRepository, seriesGames);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(seriesGames).makeAhead(SERIES_ID);
        }

        @Test
        void noLimit_isSaidWithNull() {
            GameSeries existing = series();
            existing.setPlaces(4);
            stubSeries(existing);

            GameSeries result = service.updateGameSeries(
                    new UpdateGameSeriesRequest(
                            SERIES_ID,
                            ArgumentValue.omitted(),
                            LocalTime.of(20, 30),
                            60,
                            ArgumentValue.ofNullable(null),
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            null),
                    principal());

            assertThat(result.getPlaces()).isNull();
            assertThat(result.getStartTime()).isEqualTo(LocalTime.of(20, 30));
            assertThat(result.getDurationMinutes()).isEqualTo(60);
        }

        @Test
        void afterItsLastDay_throwsEnded_andOnItsLastDayItIsStillChanged() {
            GameSeries existing = series();
            existing.setLastDay(TODAY_IN_NEW_YORK.minusDays(1));
            stubSeries(existing);
            assertThatThrownBy(() -> service.updateGameSeries(update("Renamed", null), principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
            verify(gameSeriesRepository, never()).save(any());

            existing.setLastDay(TODAY_IN_NEW_YORK);
            assertThat(service.updateGameSeries(update("Renamed", null), principal())
                            .getName())
                    .isEqualTo("Renamed");
        }

        @Test
        void aPlaceInAnotherZone_movesItsGames_afterTheSave() {
            GameSeries existing = series();
            existing.setPlace(REC_CENTER);
            stubSeries(existing);
            Place beachHall = new Place("Beach Hall", null, null, null);
            when(placeTimeZones.zoneOf(any())).thenReturn(Optional.of("Europe/Paris"));

            service.updateGameSeries(placeUpdate(beachHall, "Court 4"), principal());

            InOrder order = inOrder(gameSeriesRepository, seriesGameCommands, seriesGames);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(seriesGameCommands)
                    .change(
                            SERIES_ID,
                            valuesAt(REC_CENTER),
                            valuesAt(beachHall.withCourt("Court 4")),
                            "Europe/Paris",
                            CALLER_ID);
            order.verify(seriesGames).makeAhead(SERIES_ID);
        }

        @Test
        void aPlaceInTheSameZone_leavesItsGamesTheirZone() {
            GameSeries existing = series();
            existing.setTimeZone("Europe/Paris");
            stubSeries(existing);
            when(placeTimeZones.zoneOf(any())).thenReturn(Optional.of("Europe/Paris"));

            service.updateGameSeries(placeUpdate(REC_CENTER, null), principal());

            verify(seriesGameCommands)
                    .change(SERIES_ID, valuesAt(null), valuesAt(REC_CENTER.withCourt(null)), null, CALLER_ID);
        }

        private static SeriesGameValues valuesAt(Place place) {
            return new SeriesGameValues(LocalTime.of(19, 0), Duration.ofMinutes(90), null, place, BASKETBALL_DEFAULTS);
        }

        @Test
        void defaultsOfTheSeriesSport_replaceTheOldOnes() {
            stubSeries(series());
            GameMetadataRequest defaults = new BasketballGameMetadataRequest(BasketballFormat.THREE_ON_THREE, null);

            GameSeries result = service.updateGameSeries(update(null, defaults), principal());

            assertThat(result.getGameDefaults()).isEqualTo(defaults);
        }

        @Test
        void defaultsOfAnotherSport_areRefused() {
            GameSeries existing = series();
            stubSeries(existing);

            assertThatThrownBy(() -> service.updateGameSeries(
                            update(null, new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true)), principal()))
                    .isInstanceOf(InvalidRequestException.class);
            assertThat(existing.getGameDefaults()).isEqualTo(BASKETBALL_DEFAULTS);
            verify(gameSeriesRepository, never()).save(any());
        }
    }

    @Nested
    class EndGameSeries {

        @Test
        void setsTheLastDay_alsoToToday_andThenMakesTheMissingGames() {
            stubSeries(series());

            GameSeries result = service.endGameSeries(SERIES_ID, TODAY_IN_NEW_YORK, principal());

            assertThat(result.getLastDay()).isEqualTo(TODAY_IN_NEW_YORK);
            InOrder order = inOrder(gameSeriesRepository, seriesGames);
            order.verify(gameSeriesRepository).save(result);
            order.verify(seriesGames).makeAhead(SERIES_ID);
        }

        @Test
        void aDayBeforeTodayAtThePlace_isNotAccepted() {
            stubSeries(series());

            assertThatThrownBy(() -> service.endGameSeries(SERIES_ID, TODAY_IN_NEW_YORK.minusDays(1), principal()))
                    .isInstanceOf(InputNotAcceptedException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void theSameDayAgain_changesNothing_alsoOnceItHasPassed_andAnotherDayIsRefusedThen() {
            GameSeries ended = series();
            LocalDate lastWeek = TODAY_IN_NEW_YORK.minusDays(7);
            ended.setLastDay(lastWeek);
            stubSeries(ended);

            assertThat(service.endGameSeries(SERIES_ID, lastWeek, principal())).isSameAs(ended);
            assertThatThrownBy(() -> service.endGameSeries(SERIES_ID, TODAY_IN_NEW_YORK.plusDays(7), principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
            verify(gameSeriesRepository, never()).save(any());
            verifyNoInteractions(seriesGames);
        }
    }

    @Nested
    class FindComingDatesWithoutAGame {

        private final Instant threeWeeksLater = Instant.parse("2026-06-02T23:00:00Z");

        @Test
        void keepsComingAndSkippedDates_dropsThoseThatHaveTheirGame() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 26)});
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of(existing));
            GameSourceDateRow made = mock(GameSourceDateRow.class);
            when(made.getSourceSeriesId()).thenReturn(SERIES_ID);
            when(made.getSourceOccurrenceDate()).thenReturn(LocalDate.of(2026, 5, 19));
            when(gameRepository.findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(
                            List.of(SERIES_ID), TODAY_IN_NEW_YORK))
                    .thenReturn(List.of(made));

            assertThat(service.findComingDatesWithoutAGame(GROUP_ID, threeWeeksLater))
                    .containsExactly(
                            new SeriesDate(
                                    existing, LocalDate.of(2026, 5, 12), Instant.parse("2026-05-12T23:00:00Z"), false),
                            new SeriesDate(
                                    existing, LocalDate.of(2026, 5, 26), Instant.parse("2026-05-26T23:00:00Z"), true),
                            new SeriesDate(existing, LocalDate.of(2026, 6, 2), threeWeeksLater, false));
        }

        @Test
        void aStartThatHasPassed_andOneAfterTheEndOfTheWindow_areLeftOut() {
            GameSeries existing = series();
            existing.setDays(new DayOfWeek[] {DayOfWeek.MONDAY, DayOfWeek.TUESDAY});
            when(gameSeriesRepository.findByGroupIdOrderByIdAsc(GROUP_ID)).thenReturn(List.of(existing));

            assertThat(service.findComingDatesWithoutAGame(GROUP_ID, Instant.parse("2026-05-19T22:59:59Z")))
                    .extracting(SeriesDate::date)
                    .containsExactly(LocalDate.of(2026, 5, 12), LocalDate.of(2026, 5, 18));
        }

        @Test
        void aGroupWithoutSeries_asksForNoGames() {
            assertThat(service.findComingDatesWithoutAGame(GROUP_ID, threeWeeksLater))
                    .isEmpty();
            verifyNoInteractions(gameRepository);
        }
    }

    @Nested
    class FindForGroup {

        private final Scrollable scrollable = Scrollable.ofSize(10);

        @Test
        void member_getsTheRepositoryWindow() {
            Window<GameSeries> window = Window.from(List.of(series()), _ -> ScrollPosition.keyset(), false);
            when(gameSeriesRepository.findBy(any(Specification.class), any())).thenReturn(window);

            assertThat(service.findForGroup(GROUP_ID, false, scrollable, principal()))
                    .isSameAs(window);
            verify(permissionContext).isAllowed(any(), any(), eq(PlaygroundResourceAction.LIST));
        }

        @Test
        void nonMember_getsEmptyWindowWithoutQuerying() {
            callerIsNonMember();

            assertThat(service.findForGroup(GROUP_ID, false, scrollable, principal()))
                    .isEmpty();
            verifyNoInteractions(gameSeriesRepository);
        }
    }

    @Nested
    class FindReadableByIds {

        @Test
        void filtersOutSeriesInGroupsTheCallerCannotRead_oneCheckPerGroup() {
            GameSeries readableA = series();
            GameSeries readableB = series();
            readableB.setId(301L);
            GameSeries hidden = series();
            hidden.setId(302L);
            hidden.setGroupId(500L);
            when(gameSeriesRepository.findAllById(any())).thenReturn(List.of(readableA, readableB, hidden));
            when(permissionContext.isAllowed(any(), any(), eq(PlaygroundResourceAction.READ)))
                    .thenAnswer(inv -> GROUP_ID.toString().equals(communityIdOf(inv.getArgument(1))));

            Map<Long, GameSeries> result = service.findReadableByIds(Set.of(SERIES_ID, 301L, 302L), principal());

            assertThat(result).containsOnlyKeys(SERIES_ID, 301L);
            verify(permissionContext, times(2)).isAllowed(any(), any(), eq(PlaygroundResourceAction.READ));
        }

        @Test
        void emptyInput_returnsEmpty() {
            assertThat(service.findReadableByIds(Set.of(), principal())).isEmpty();
            verify(gameSeriesRepository, never()).findAllById(any());
        }
    }

    @Nested
    class SkipDates {

        private final LocalDate date = LocalDate.of(2026, 6, 2);
        private final LocalDate later = LocalDate.of(2026, 6, 9);

        @Test
        void add_appendsDateInAscendingOrder() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {later});
            stubSeries(existing);

            GameSeries result = service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).containsExactly(date, later);
        }

        @Test
        void add_existingDate_isNoOp() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {date});
            stubSeries(existing);

            GameSeries result = service.addGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).containsExactly(date);
        }

        @Test
        void add_aDateThatHasItsGame_isRefused_beforeTouchingTheArray() {
            GameSeries existing = series();
            stubSeries(existing);
            when(gameRepository.findBySourceSeriesIdAndSourceOccurrenceDate(SERIES_ID, date))
                    .thenReturn(Optional.of(new Game()));

            assertThatThrownBy(() -> service.addGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isInstanceOf(DateHasItsGameException.class);
            assertThat(existing.getSkipDates()).isEmpty();
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void add_aDateOnWhichNoGameIsToCome_isNotAccepted_andTheDatesBesideItAre() {
            GameSeries existing = series();
            existing.setDays(new DayOfWeek[] {DayOfWeek.MONDAY, DayOfWeek.TUESDAY});
            existing.setLastDay(date);
            stubSeries(existing);
            LocalDate startedToday = TODAY_IN_NEW_YORK;
            LocalDate aWednesday = date.minusDays(6);
            LocalDate afterTheLastDay = later;

            for (LocalDate notComing : List.of(startedToday, aWednesday, afterTheLastDay)) {
                assertThatThrownBy(() -> service.addGameSeriesSkipDate(SERIES_ID, notComing, principal()))
                        .as(notComing.toString())
                        .isInstanceOf(InputNotAcceptedException.class);
            }
            verify(gameSeriesRepository, never()).save(any());

            service.addGameSeriesSkipDate(SERIES_ID, TODAY_IN_NEW_YORK.plusDays(1), principal());
            service.addGameSeriesSkipDate(SERIES_ID, date, principal());
            assertThat(existing.getSkipDates()).containsExactly(TODAY_IN_NEW_YORK.plusDays(1), date);
        }

        @Test
        void afterTheLastDay_onlyWhatIsSoAlreadySucceeds() {
            LocalDate skipped = TODAY_IN_NEW_YORK.minusDays(6);
            GameSeries ended = series();
            ended.setSkipDates(new LocalDate[] {skipped});
            ended.setLastDay(TODAY_IN_NEW_YORK.minusDays(1));
            stubSeries(ended);

            assertThat(service.addGameSeriesSkipDate(SERIES_ID, skipped, principal()))
                    .isSameAs(ended);
            assertThat(service.removeGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isSameAs(ended);
            assertThatThrownBy(() -> service.addGameSeriesSkipDate(SERIES_ID, date, principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
            assertThatThrownBy(() -> service.removeGameSeriesSkipDate(SERIES_ID, skipped, principal()))
                    .isInstanceOf(GameSeriesEndedException.class);
            verify(gameSeriesRepository, never()).save(any());
        }

        @Test
        void remove_dropsDate_andThenMakesItsGame() {
            GameSeries existing = series();
            existing.setSkipDates(new LocalDate[] {date, later});
            stubSeries(existing);

            GameSeries result = service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).containsExactly(later);
            InOrder order = inOrder(gameSeriesRepository, seriesGames);
            order.verify(gameSeriesRepository).save(existing);
            order.verify(seriesGames).makeAhead(SERIES_ID);
        }

        @Test
        void remove_absentDate_isNoOp() {
            stubSeries(series());

            GameSeries result = service.removeGameSeriesSkipDate(SERIES_ID, date, principal());

            assertThat(result.getSkipDates()).isEmpty();
            verifyNoInteractions(seriesGames);
        }
    }

    private static String communityIdOf(PermissionResource resource) {
        return resource.getAttributes()
                .get("communityId")
                .getAttributeValue()
                .toValue()
                .getStringValue();
    }
}
