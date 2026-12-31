package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GamePlaces;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.SeriesGameCommands;
import com.wilton.playground.core.service.Venues;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.core.service.dto.event.GamesChangedEvent;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;

class SeriesGameCommandsImplTest {

    private static final Long SERIES_ID = 300L;
    private static final Long ADMIN_ID = 7L;
    private static final Instant NOW = Instant.parse("2026-03-01T12:00:00Z");
    private static final Instant TOMORROW = Instant.parse("2026-03-02T12:00:00Z");
    private static final String NEW_YORK = "America/New_York";

    private static final Place REC_CENTER = new Place("Rec Center", null, null, "Court 1");
    private static final Place BEACH_HALL = new Place("Beach Hall", null, null, "Court 4");

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameCommands gameCommands;

    @Mock
    private PlaceTimeZones placeTimeZones;

    @Mock
    private GameMetadataService gameMetadataService;

    @Mock
    private GameAnswers gameAnswers;

    @Mock
    private GameReminderMarks gameReminderMarks;

    @Mock
    private StandingInvitations standingInvitations;

    @Mock
    private GamePlaces gamePlaces;

    @Mock
    private Venues venues;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private SeriesGameCommands commands;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(gameAnswers.isComing(any())).thenReturn(true);
        commands = new SeriesGameCommandsImpl(
                gameRepository,
                gameAthleteRepository,
                gameWriteGate,
                gameCommands,
                new GameMover(
                        placeTimeZones, gameAnswers, gameReminderMarks, mock(), mock(), applicationEventPublisher),
                gameMetadataService,
                gameAnswers,
                standingInvitations,
                gamePlaces,
                venues,
                gameEventPublisher,
                applicationEventPublisher,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void aNewPlaceInAnotherZone_decidesFromTheLockedRows_andTellsOnlyThePagesAndAthletesOfTheGamesItMoves() {
        Game untouched = game(1L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
        Game onAnotherCourt = game(2L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER.withCourt("Court 2"));
        Game movedByHand = game(3L, GameStatus.SCHEDULED, TOMORROW, new Place("A park", null, null, "Court 1"));
        Game started = game(4L, GameStatus.IN_PROGRESS, TOMORROW, REC_CENTER);
        Game past = game(5L, GameStatus.SCHEDULED, NOW, REC_CENTER);
        Game cancelled = game(6L, GameStatus.CANCELLED, TOMORROW, REC_CENTER);
        stubLocked(untouched, onAnotherCourt, movedByHand, started, past, cancelled);

        commands.change(SERIES_ID, at(REC_CENTER), at(BEACH_HALL), NEW_YORK, ADMIN_ID);

        assertThat(List.of(untouched, onAnotherCourt, cancelled)).allSatisfy(game -> {
            assertThat(game.getPlace()).isEqualTo(BEACH_HALL);
            assertThat(game.getTimeZone()).isEqualTo(NEW_YORK);
            assertThat(game.getStartDate()).isEqualTo(TOMORROW.plus(Duration.ofHours(5)));
            assertThat(game.getEndDate()).isEqualTo(TOMORROW.plus(Duration.ofHours(6)));
            verify(gameEventPublisher).pushGameChanged(game.getId());
        });
        assertThat(List.of(movedByHand, started, past)).allSatisfy(game -> {
            assertThat(game.getPlace()).isNotEqualTo(BEACH_HALL);
            assertThat(game.getTimeZone()).isEqualTo("UTC");
        });
        verifyNoMoreInteractions(gameEventPublisher);
        ArgumentCaptor<GamesChangedEvent> changed = ArgumentCaptor.forClass(GamesChangedEvent.class);
        verify(applicationEventPublisher).publishEvent(changed.capture());
        verifyNoMoreInteractions(applicationEventPublisher);
        assertThat(changed.getValue())
                .extracting(
                        GamesChangedEvent::actorId,
                        GamesChangedEvent::gameIds,
                        GamesChangedEvent::gameIdsWithAnotherStart)
                .containsExactly(ADMIN_ID, Set.of(1L, 2L), Set.of());
    }

    @Test
    void aGameStartsWhileItsSeriesIsBeingChanged_theChangeIsNotRefused() {
        Game untouched = game(1L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
        stubLocked(untouched);
        when(gameAnswers.isComing(any())).thenReturn(true, false);

        commands.change(SERIES_ID, at(REC_CENTER), at(BEACH_HALL), null, ADMIN_ID);

        assertThat(untouched.getPlace()).isEqualTo(BEACH_HALL);
    }

    @Test
    void onlyTheCourtChanges_soAGameOnAnotherCourtKeepsIt_andWithoutANewZoneAGameKeepsItsOwn() {
        Game untouched = game(1L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
        Game onAnotherCourt = game(2L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER.withCourt("Court 2"));
        stubLocked(untouched, onAnotherCourt);

        commands.change(SERIES_ID, at(REC_CENTER), at(REC_CENTER.withCourt("Court 5")), null, ADMIN_ID);

        assertThat(untouched.getPlace().court()).isEqualTo("Court 5");
        assertThat(untouched.getTimeZone()).isEqualTo("UTC");
        assertThat(onAnotherCourt.getPlace().court()).isEqualTo("Court 2");
    }

    @Test
    void aSeriesThatHadNoPlace_givesItsFirstOneToGamesWithoutAPlace() {
        Game withoutAPlace = game(1L, GameStatus.SCHEDULED, TOMORROW, null);
        Game movedByHand = game(2L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
        stubLocked(withoutAPlace, movedByHand);

        commands.change(SERIES_ID, at(null), at(BEACH_HALL), null, ADMIN_ID);

        assertThat(withoutAPlace.getPlace()).isEqualTo(BEACH_HALL);
        assertThat(movedByHand.getPlace()).isEqualTo(REC_CENTER);
    }

    @Test
    void aNewZoneWithoutANewPlace_isOnlyForTheGamesAtThePlaceAndTimeOfTheSeries() {
        Game untouched = game(1L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
        Game elsewhere = game(2L, GameStatus.SCHEDULED, TOMORROW, BEACH_HALL);
        Game later = game(3L, GameStatus.SCHEDULED, TOMORROW.plus(Duration.ofHours(1)), REC_CENTER);
        stubLocked(untouched, elsewhere, later);

        commands.change(SERIES_ID, at(REC_CENTER), at(REC_CENTER), NEW_YORK, ADMIN_ID);

        assertThat(untouched.getTimeZone()).isEqualTo(NEW_YORK);
        assertThat(untouched.getStartDate()).isEqualTo(TOMORROW.plus(Duration.ofHours(5)));
        assertThat(List.of(elsewhere, later))
                .allSatisfy(game -> assertThat(game.getTimeZone()).isEqualTo("UTC"));
        assertThat(later.getStartDate()).isEqualTo(TOMORROW.plus(Duration.ofHours(1)));
    }

    @Test
    void nothingNew_readsAndLocksNothing() {
        commands.change(SERIES_ID, at(REC_CENTER), at(REC_CENTER), null, ADMIN_ID);

        verifyNoInteractions(gameRepository, gameWriteGate);
    }

    private static SeriesGameValues at(Place place) {
        return new SeriesGameValues(
                LocalTime.NOON, Duration.ofHours(1), null, place, new BaseballGameMetadataRequest(null));
    }

    private static Game game(Long id, GameStatus status, Instant start, Place place) {
        Game game = new Game();
        game.setId(id);
        game.setGameStatus(status);
        game.setSourceOccurrenceDate(LocalDate.of(2026, 3, 2));
        game.setStartDate(start);
        game.setEndDate(start.plus(Duration.ofHours(1)));
        game.setTimeZone("UTC");
        game.setPlace(place);
        return game;
    }

    private void stubLocked(Game... games) {
        List<Long> ids = Stream.of(games).map(Game::getId).toList();
        when(gameRepository.findComingOrCancelledIdsBySourceSeriesId(SERIES_ID, NOW))
                .thenReturn(ids);
        List<LockedGame> locked = Stream.of(games).map(GameParentLocks::locked).toList();
        when(gameWriteGate.lockForWrite(ids)).thenReturn(locked);
    }
}
