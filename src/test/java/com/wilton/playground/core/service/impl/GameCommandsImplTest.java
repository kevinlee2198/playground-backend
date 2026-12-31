package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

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
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameParentLocks;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.FileRemoval;
import com.wilton.playground.user.domain.Person;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class GameCommandsImplTest {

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
    private GameMover gameMover;

    @Mock
    private GameReminderMarks gameReminderMarks;

    @Mock
    private GameResultRepository gameResultRepository;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    @Mock
    private GameEventPublisher gameEventPublisher;

    @Mock
    private GameStatsPresence gameStatsPresence;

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
                gameStatsPresence,
                gameAnswers,
                gameMover,
                gameReminderMarks,
                gameResultRepository,
                applicationEventPublisher,
                fileRemoval);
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
}
