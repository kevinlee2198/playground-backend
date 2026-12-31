package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.FileRemoval;
import com.wilton.playground.user.domain.Person;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class GameCommandsImplTest {

    private static final Instant NOW = Instant.parse("2026-03-01T12:00:00Z");

    @Mock
    private GameCreation gameCreation;

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameSideRepository gameSideRepository;

    @Mock
    private GameInvitationRepository gameInvitationRepository;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @Mock
    private FileRemoval fileRemoval;

    @Mock
    private GameAthleteRepository gameAthleteRepository;

    @Mock
    private GameAthleteAdder gameAthleteAdder;

    @Mock
    private GameAnswers gameAnswers;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameWriteGate gameWriteGate;

    @Mock
    private GameStatsPresence gameStatsPresence;

    @Mock
    private PlaceTimeZones placeTimeZones;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private GameCommands gameCommands;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gameCommands = new GameCommandsImpl(
                gameCreation,
                gameRepository,
                gameSideRepository,
                gameInvitationRepository,
                gameMediaRepository,
                gameAthleteRepository,
                gameAthleteAdder,
                gameEventPublisher,
                gameWriteGate,
                new GameMover(placeTimeZones, applicationEventPublisher),
                gameStatsPresence,
                gameAnswers,
                fileRemoval,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void deleteGames_locksWhatBelongsToThem_deletesThem_andThenTheirFiles() {
        gameCommands.deleteGames(List.of(lockedGame(1L), lockedGame(2L)));

        List<Long> ids = List.of(1L, 2L);
        InOrder order =
                inOrder(gameSideRepository, gameInvitationRepository, gameMediaRepository, gameRepository, fileRemoval);
        order.verify(gameSideRepository).findWithLockByGame_IdInOrderByIdAsc(ids);
        order.verify(gameInvitationRepository).findWithLockByGame_IdInOrderByIdAsc(ids);
        order.verify(gameMediaRepository).findWithLockByGame_IdInOrderByIdAsc(ids);
        order.verify(gameRepository).deleteAllByIdInBatch(ids);
        order.verify(fileRemoval).removeAllOf(UploadPurpose.GAME_MEDIA, ids);
        verifyNoInteractions(gameEventPublisher);
    }

    private static LockedGame lockedGame(Long id) {
        Game game = new Game();
        game.setId(id);
        return GameParentLocks.locked(game);
    }

    @Nested
    class RefreshSide {
        private static final Long GAME_ID = 1L;
        private static final Long SIDE_ID = 10L;
        private static final Long OTHER_SIDE_ID = 11L;

        private final GameSide side = new GameSide();
        private final GameAthlete withoutASide = new GameAthlete(new Game(), Person.ofAccount(40L), null);
        private LockedGame locked;

        @BeforeEach
        void setUpSide() {
            locked = lockedGame(GAME_ID);
            side.setId(SIDE_ID);
            side.setName("Home");
            side.setColor("blue");
            GameSide otherSide = new GameSide();
            otherSide.setId(OTHER_SIDE_ID);
            when(gameSideRepository.findWithLockById(SIDE_ID)).thenReturn(Optional.of(side));
            when(gameAthleteRepository.findByGame_IdOrderByIdAsc(GAME_ID))
                    .thenReturn(List.of(
                            new GameAthlete(side, Person.ofAccount(20L)),
                            new GameAthlete(side, Person.ofAccount(21L)),
                            new GameAthlete(side, Person.guest("Dave", 20L)),
                            new GameAthlete(otherSide, Person.ofAccount(30L)),
                            withoutASide));
        }

        @Test
        void whoSaidSomethingBeforeTheTeamWasNamed_getsOnTheSide_withTheirAnswer() {
            withoutASide.sayOut();

            gameCommands.refreshSide(locked, SIDE_ID, "Home", "blue", Set.of(20L, 21L, 40L));

            assertThat(withoutASide.getSide()).isSameAs(side);
            assertThat(withoutASide.getAnswer()).isEqualTo(GameAnswer.OUT);
            verify(gameAthleteAdder).addAccounts(side, Set.of());
            verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void takesOffWhoIsNotNamed_addsWhoIsNew_andTellsTheOpenPagesOnce() {
            GameSide refreshed = gameCommands.refreshSide(locked, SIDE_ID, "Home", "blue", Set.of(20L, 22L));

            assertThat(refreshed).isSameAs(side);
            verify(gameAthleteRepository).deleteBySideIdAndUserIdIn(SIDE_ID, Set.of(21L));
            verify(gameAthleteAdder).addAccounts(side, Set.of(22L));
            verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void anAthleteOfTheOtherSide_staysThere_andNothingIsNew() {
            gameCommands.refreshSide(locked, SIDE_ID, "Home", "blue", Set.of(20L, 21L, 30L));

            verify(gameAthleteAdder).addAccounts(side, Set.of());
            assertNobodyIsTakenOff();
        }

        @ParameterizedTest
        @CsvSource({"Renamed, blue", "Home, red", "Home,"})
        void aNewNameOrColor_isSaid(String name, String color) {
            gameCommands.refreshSide(locked, SIDE_ID, name, color, Set.of(20L, 21L));

            assertThat(side.getName()).isEqualTo(name);
            assertThat(side.getColor()).isEqualTo(color);
            verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void nobodyNamed_leavesOnlyTheGuests() {
            gameCommands.refreshSide(locked, SIDE_ID, "Home", "blue", Set.of());

            verify(gameAthleteRepository).deleteBySideIdAndUserIdIn(SIDE_ID, Set.of(20L, 21L));
            verify(gameEventPublisher).pushGameChanged(GAME_ID);
        }

        @Test
        void nothingNew_isNotSaid() {
            gameCommands.refreshSide(locked, SIDE_ID, "Home", "blue", Set.of(20L, 21L));

            assertNobodyIsTakenOff();
        }

        @Test
        void aGameWithNumbers_keepsEverybodyAndTheOldName() {
            when(gameStatsPresence.hasNumbers(GAME_ID)).thenReturn(true);

            assertThatThrownBy(() -> gameCommands.refreshSide(locked, SIDE_ID, "Renamed", "red", Set.of(20L)))
                    .isInstanceOf(WrongStateException.class);

            assertThat(side.getName()).isEqualTo("Home");
            verifyNoInteractions(gameAthleteRepository, gameAthleteAdder, gameEventPublisher);
        }

        private void assertNobodyIsTakenOff() {
            verify(gameAthleteRepository, never()).deleteBySideIdAndUserIdIn(any(), any());
            verifyNoInteractions(gameEventPublisher);
        }
    }

    @Nested
    class CancelForOwnerArchive {
        private static final Instant ARCHIVED_AT = Instant.parse("2026-03-01T12:00:00Z");
        private static final Long LEAGUE_ID = 7L;

        @Test
        void upcomingScheduledGames_cancelledInIdOrder_returnsTheirIds() {
            Game g1 = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            Game g2 = leagueGame(2L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(2)));
            stubLocked(List.of(1L, 2L), g1, g2);

            List<Long> result = gameCommands.cancelForOwnerArchive(List.of(1L, 2L), ARCHIVED_AT);

            assertThat(result).containsExactly(1L, 2L);
            assertThat(g1.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            assertThat(g2.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            InOrder order = inOrder(gameRepository);
            order.verify(gameRepository).findWithLockByIdInOrderByIdAsc(List.of(1L, 2L));
            order.verify(gameRepository).save(g1);
            order.verify(gameRepository).save(g2);
        }

        @Test
        void decidesFromTheLockedRows_skipsStartedPastCancelledAndStartingAtTheArchive() {
            Game started = leagueGame(1L, GameStatus.IN_PROGRESS, ARCHIVED_AT.plus(Duration.ofDays(1)));
            Game past = leagueGame(2L, GameStatus.SCHEDULED, ARCHIVED_AT.minus(Duration.ofHours(1)));
            Game cancelled = leagueGame(3L, GameStatus.CANCELLED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            Game atTheArchive = leagueGame(4L, GameStatus.SCHEDULED, ARCHIVED_AT);
            List<Long> ids = List.of(1L, 2L, 3L, 4L);
            stubLocked(ids, started, past, cancelled, atTheArchive);

            List<Long> result = gameCommands.cancelForOwnerArchive(ids, ARCHIVED_AT);

            assertThat(result).isEmpty();
            assertThat(started.getGameStatus()).isEqualTo(GameStatus.IN_PROGRESS);
            assertThat(past.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            assertThat(cancelled.getGameStatus()).isEqualTo(GameStatus.CANCELLED);
            assertThat(atTheArchive.getGameStatus()).isEqualTo(GameStatus.SCHEDULED);
            verify(gameRepository, never()).save(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void ownerArchive_onlyPushes() {
            Game game = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            stubLocked(List.of(1L), game);

            gameCommands.cancelForOwnerArchive(List.of(1L), ARCHIVED_AT);

            verify(gameEventPublisher).pushGameChanged(1L);
            verifyNoMoreInteractions(gameEventPublisher);
        }

        @Test
        void emptyIds_locksNothing() {
            List<Long> result = gameCommands.cancelForOwnerArchive(List.of(), ARCHIVED_AT);

            assertThat(result).isEmpty();
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
            verifyNoInteractions(gameEventPublisher);
        }

        @Test
        void neverLoadsAGameBeforeTheLock() {
            Game game = leagueGame(1L, GameStatus.SCHEDULED, ARCHIVED_AT.plus(Duration.ofDays(1)));
            stubLocked(List.of(1L), game);

            gameCommands.cancelForOwnerArchive(List.of(1L), ARCHIVED_AT);

            // The ordered locked finder is the only read: an earlier unlocked load would leave a managed, stale Game.
            verify(gameRepository).findWithLockByIdInOrderByIdAsc(List.of(1L));
            verify(gameRepository).save(game);
            verifyNoMoreInteractions(gameRepository);
        }

        @Test
        void joinsTheCallersTransactionOnly() throws NoSuchMethodException {
            Transactional transactional = GameCommandsImpl.class
                    .getMethod("cancelForOwnerArchive", Collection.class, Instant.class)
                    .getAnnotation(Transactional.class);

            assertThat(transactional).isNotNull();
            assertThat(transactional.propagation()).isEqualTo(Propagation.MANDATORY);
        }

        private Game leagueGame(Long id, GameStatus status, Instant startDate) {
            Game game = new Game();
            game.setId(id);
            game.setGameStatus(status);
            LeagueOfGame.setLeagueId(game, LEAGUE_ID);
            game.setStartDate(startDate);
            return game;
        }

        private void stubLocked(List<Long> ids, Game... lockedRows) {
            when(gameRepository.findWithLockByIdInOrderByIdAsc(ids)).thenReturn(List.of(lockedRows));
            when(gameRepository.save(any(Game.class))).thenAnswer(inv -> inv.getArgument(0));
        }
    }

    @Nested
    class MoveWithSeries {

        private static final Long SERIES_ID = 300L;
        private static final Long ADMIN_ID = 7L;
        private static final Instant TOMORROW = NOW.plus(Duration.ofDays(1));

        private static final Place REC_CENTER = new Place("Rec Center", null, null, "Court 1");
        private static final Place BEACH_HALL = new Place("Beach Hall", null, null, "Court 4");

        @Test
        void decidesFromTheLockedRows_andTellsOnlyThePagesAndAthletesOfTheGamesItMoves() {
            Game untouched = seriesGame(1L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
            Game onAnotherCourt = seriesGame(2L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER.withCourt("Court 2"));
            Game movedByHand =
                    seriesGame(3L, GameStatus.SCHEDULED, TOMORROW, new Place("A park", null, null, "Court 1"));
            Game started = seriesGame(4L, GameStatus.IN_PROGRESS, TOMORROW, REC_CENTER);
            Game past = seriesGame(5L, GameStatus.SCHEDULED, NOW, REC_CENTER);
            stubLocked(untouched, onAnotherCourt, movedByHand, started, past);

            gameCommands.moveWithSeries(SERIES_ID, REC_CENTER, BEACH_HALL, "America/New_York", ADMIN_ID);

            assertThat(List.of(untouched, onAnotherCourt)).allSatisfy(game -> {
                assertThat(game.getPlace()).isEqualTo(BEACH_HALL);
                assertThat(game.getTimeZone()).isEqualTo("America/New_York");
                assertThat(game.getStartDate()).isEqualTo(TOMORROW.plus(Duration.ofHours(5)));
                verify(gameEventPublisher).pushGameChanged(game.getId());
            });
            assertThat(List.of(movedByHand, started, past)).allSatisfy(game -> {
                assertThat(game.getPlace()).isNotEqualTo(BEACH_HALL);
                assertThat(game.getTimeZone()).isEqualTo("UTC");
            });
            verifyNoMoreInteractions(gameEventPublisher);
            ArgumentCaptor<GameMovedEvent> moved = ArgumentCaptor.forClass(GameMovedEvent.class);
            verify(applicationEventPublisher, times(2)).publishEvent(moved.capture());
            assertThat(moved.getAllValues())
                    .extracting(GameMovedEvent::gameId, GameMovedEvent::actorId, GameMovedEvent::previousStart)
                    .containsExactly(tuple(1L, ADMIN_ID, null), tuple(2L, ADMIN_ID, null));
        }

        @Test
        void onlyTheCourtChanges_soAGameOnAnotherCourtKeepsIt_andWithoutANewZoneAGameKeepsItsOwn() {
            Game untouched = seriesGame(1L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
            Game onAnotherCourt = seriesGame(2L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER.withCourt("Court 2"));
            stubLocked(untouched, onAnotherCourt);

            gameCommands.moveWithSeries(SERIES_ID, REC_CENTER, REC_CENTER.withCourt("Court 5"), null, ADMIN_ID);

            assertThat(untouched.getPlace().court()).isEqualTo("Court 5");
            assertThat(untouched.getTimeZone()).isEqualTo("UTC");
            assertThat(onAnotherCourt.getPlace().court()).isEqualTo("Court 2");
        }

        @Test
        void aSeriesThatHadNoPlace_givesItsFirstOneToGamesWithoutAPlace() {
            Game withoutAPlace = seriesGame(1L, GameStatus.SCHEDULED, TOMORROW, null);
            Game movedByHand = seriesGame(2L, GameStatus.SCHEDULED, TOMORROW, REC_CENTER);
            stubLocked(withoutAPlace, movedByHand);

            gameCommands.moveWithSeries(SERIES_ID, null, BEACH_HALL, null, ADMIN_ID);

            assertThat(withoutAPlace.getPlace()).isEqualTo(BEACH_HALL);
            assertThat(movedByHand.getPlace()).isEqualTo(REC_CENTER);
        }

        @Test
        void theSamePlace_readsAndLocksNothing() {
            gameCommands.moveWithSeries(SERIES_ID, REC_CENTER, REC_CENTER, null, ADMIN_ID);

            verifyNoInteractions(gameRepository, gameWriteGate);
        }

        private Game seriesGame(Long id, GameStatus status, Instant startDate, Place place) {
            Game game = new Game();
            game.setId(id);
            game.setGameStatus(status);
            game.setStartDate(startDate);
            game.setTimeZone("UTC");
            game.setPlace(place);
            return game;
        }

        private void stubLocked(Game... games) {
            List<Long> ids = Stream.of(games).map(Game::getId).toList();
            when(gameRepository.findComingIdsBySourceSeriesId(SERIES_ID, NOW)).thenReturn(ids);
            List<LockedGame> locked =
                    Stream.of(games).map(GameParentLocks::locked).toList();
            when(gameWriteGate.lockForWrite(ids)).thenReturn(locked);
        }
    }
}
