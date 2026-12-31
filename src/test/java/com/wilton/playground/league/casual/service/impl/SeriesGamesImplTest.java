package com.wilton.playground.league.casual.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSourceDateRow;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.TennisGameMetadataRequest;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.repository.GameSeriesRepository;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.casual.repository.SeriesRegularRepository;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class SeriesGamesImplTest {

    private static final Long GROUP_ID = 99L;
    private static final Long SERIES_ID = 300L;
    private static final LocalDate MONDAY_MAY_11 = LocalDate.of(2026, 5, 11);

    @Mock
    private GameSeriesRepository gameSeriesRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private OwnerArchiveGate ownerArchiveGate;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameCommands gameCommands;

    private GameSeries series;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        series = new GameSeries();
        series.setId(SERIES_ID);
        series.setGroupId(GROUP_ID);
        series.setEveryWeeks(1);
        series.setDays(new DayOfWeek[] {DayOfWeek.MONDAY});
        series.setFirstDay(LocalDate.of(2026, 4, 20));
        series.setStartTime(LocalTime.of(19, 0));
        series.setDurationMinutes(90);
        series.setPlaces(4);
        series.setSportType(SportType.TENNIS);
        series.setGameDefaults(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.of(GROUP_ID));
        when(gameSeriesRepository.findByIdForUpdate(SERIES_ID)).thenReturn(Optional.of(series));
        Group group = new Group();
        group.setId(GROUP_ID);
        group.setTimezone("America/New_York");
        when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
        when(gameCommands.createWithoutAnOwner(any(), any())).thenReturn(new Game());
    }

    @Test
    void aGame_hasEverythingItsSeriesSays() {
        Place place = new Place("Beach Hall", null, null, "Court 1");
        series.setPlace(place);
        series.setTimeZone("America/Los_Angeles");

        CreateGameRequest request = madeAt("2026-05-11T15:00:00Z").getFirst();

        assertThat(request.getLocalStart()).isEqualTo(MONDAY_MAY_11.atTime(19, 0));
        assertThat(request.getTimeZone()).isEqualTo("America/Los_Angeles");
        assertThat(request.getPlace()).isEqualTo(place);
        assertThat(request.getDuration()).isEqualTo(Duration.ofMinutes(90));
        assertThat(request.getPlaces()).isEqualTo(4);
        assertThat(request.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
        assertThat(request.getGroupId()).isEqualTo(GROUP_ID);
        assertThat(request.getSeasonId()).isNull();
        assertThat(request.getSourceSeriesId()).isEqualTo(SERIES_ID);
        assertThat(request.getSourceOccurrenceDate()).isEqualTo(MONDAY_MAY_11);
        assertThat(request.getMetadata()).isEqualTo(new TennisGameMetadataRequest(TennisFormat.SINGLES, 3, true));
    }

    @Test
    void theDatesFromTodayToTheSameDayTwoWeeksLater_getAGame() {
        assertThat(datesMadeAt("2026-05-11T15:00:00Z"))
                .containsExactly(MONDAY_MAY_11, LocalDate.of(2026, 5, 18), LocalDate.of(2026, 5, 25));
    }

    @Test
    void aRunAtEightInTheEvening_makesNoGameForTodayAtSeven() {
        assertThat(datesMadeAt("2026-05-12T00:00:00Z"))
                .containsExactly(LocalDate.of(2026, 5, 18), LocalDate.of(2026, 5, 25));
    }

    @Test
    void today_isTheDayAtThePlace_whereItIsAlreadyTomorrow() {
        series.setTimeZone("Pacific/Auckland");

        assertThat(datesMadeAt("2026-05-10T13:00:00Z"))
                .containsExactly(MONDAY_MAY_11, LocalDate.of(2026, 5, 18), LocalDate.of(2026, 5, 25));
    }

    @Test
    void sevenInTheEvening_staysSevenInTheEvening_acrossAChangeOfClocks() {
        assertThat(madeAt("2026-10-25T15:00:00Z"))
                .extracting(CreateGameRequest::getLocalStart)
                .containsExactly(LocalDateTime.parse("2026-10-26T19:00"), LocalDateTime.parse("2026-11-02T19:00"));
    }

    @Test
    void aSkippedDate_andADateThatHasItsGame_getNone() {
        series.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 18)});
        GameSourceDateRow row = mock(GameSourceDateRow.class);
        when(row.getSourceOccurrenceDate()).thenReturn(MONDAY_MAY_11);
        when(gameRepository.findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(
                        List.of(SERIES_ID), MONDAY_MAY_11))
                .thenReturn(List.of(row));

        assertThat(datesMadeAt("2026-05-11T15:00:00Z")).containsExactly(LocalDate.of(2026, 5, 25));
    }

    @Test
    void theGroupIsLocked_thenTheSeries_thenTheGamesAreRead() {
        madeAt("2026-05-11T15:00:00Z");

        InOrder order = inOrder(ownerArchiveGate, gameSeriesRepository, gameRepository);
        order.verify(ownerArchiveGate).lockArchived(GROUP_ID);
        order.verify(gameSeriesRepository).findByIdForUpdate(SERIES_ID);
        order.verify(gameRepository).findBySourceSeriesIdInAndSourceOccurrenceDateGreaterThanEqual(any(), any());
    }

    @Test
    void anArchivedGroup_andASeriesThatIsGone_getNothing() {
        when(ownerArchiveGate.lockArchived(GROUP_ID)).thenReturn(true);
        seriesGamesAt("2026-05-11T15:00:00Z").makeAhead(SERIES_ID);
        verify(gameSeriesRepository, never()).findByIdForUpdate(any());

        when(gameSeriesRepository.findGroupIdById(SERIES_ID)).thenReturn(Optional.empty());
        seriesGamesAt("2026-05-11T15:00:00Z").makeAhead(SERIES_ID);
        verifyNoInteractions(gameCommands);
    }

    @Test
    void aSeriesWhoseLastDayWasYesterdayInUtc_mayStillHaveItAtItsPlace() {
        seriesGamesAt("2026-05-12T02:20:00Z").findIdsOfRunningSeries();

        verify(gameSeriesRepository).findIdsWithoutALastDayBefore(eq(MONDAY_MAY_11));
    }

    private List<LocalDate> datesMadeAt(String now) {
        return madeAt(now).stream()
                .map(CreateGameRequest::getSourceOccurrenceDate)
                .toList();
    }

    private List<CreateGameRequest> madeAt(String now) {
        seriesGamesAt(now).makeAhead(SERIES_ID);
        ArgumentCaptor<CreateGameRequest> requests = ArgumentCaptor.forClass(CreateGameRequest.class);
        verify(gameCommands, atLeast(0)).createWithoutAnOwner(requests.capture(), any());
        return requests.getAllValues();
    }

    private SeriesGamesImpl seriesGamesAt(String now) {
        return new SeriesGamesImpl(
                gameSeriesRepository,
                mock(SeriesRegularRepository.class),
                new SeriesTimeZones(groupRepository, mock(PlaceTimeZones.class)),
                ownerArchiveGate,
                gameRepository,
                gameCommands,
                Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
    }
}
