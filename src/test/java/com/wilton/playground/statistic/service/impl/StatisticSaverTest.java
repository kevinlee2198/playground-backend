package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.shared.StatCategory;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.LeagueOfGame;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameSideService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.repository.AppliedStatsSaves;
import com.wilton.playground.statistic.repository.AppliedStatsSaves.AppliedStatsSave;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.GameStatsService;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.user.domain.Person;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class StatisticSaverTest {

    private static final long GAME_ID = 1L;
    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final PlaygroundPrincipal SAVER = TestConstants.principal(1L);
    private static final GameQuestion OWN_ROW = GameQuestion.ofGame(GAME_ID, GameAction.ENTER_OWN_STATS);
    private static final GameQuestion ANY_ROW = GameQuestion.ofGame(GAME_ID, GameAction.ENTER_STATS);

    private final BasketballStatsRepository repository = mock(BasketballStatsRepository.class);
    private final GameService gameService = mock(GameService.class);
    private final GameSideService gameSideService = mock(GameSideService.class);
    private final GameActions gameActions = mock(GameActions.class);
    private final GameWriteGate gameWriteGate = mock(GameWriteGate.class);
    private final AdvisoryLock advisoryLock = mock(AdvisoryLock.class);
    private final AppliedStatsSaves appliedStatsSaves = mock(AppliedStatsSaves.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final GameStatsService gameStatsService = mock(GameStatsService.class);
    private final Game game = game();
    private final GameParentLock parentLock = parentLock(Set.of(), game);

    private final StatisticCategory<BasketballStats> category =
            new StatisticCategory<>(StatCategory.BASKETBALL, BasketballStats.SHEET, repository);

    private final StatisticSaver saver = new StatisticSaver(
            gameService,
            gameSideService,
            gameActions,
            gameWriteGate,
            advisoryLock,
            appliedStatsSaves,
            gameStatsService,
            transactions);

    @BeforeEach
    void aWritableGameWithEveryoneInIt() {
        when(transactions.getTransaction(any())).thenAnswer(_ -> new SimpleTransactionStatus());
        when(appliedStatsSaves.flushAndWaitToAdd(any(), any())).thenReturn(true);
        when(gameWriteGate.lockParentsOf(Set.of(GAME_ID))).thenReturn(parentLock);
        when(gameService.getGames(eq(Set.of(GAME_ID)), any(Scrollable.class), any(PlaygroundPrincipal.class)))
                .thenReturn(Window.from(List.of(game), _ -> ScrollPosition.offset(), false));
        when(gameSideService.getAthletesOfGame(GAME_ID))
                .thenReturn(LongStream.rangeClosed(1, 200)
                        .mapToObj(userId -> athlete(athleteIdOf(userId), Person.ofAccount(userId)))
                        .toList());
        when(repository.saveAll(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void locksInOneOrder_andReadsTheRowsBehindTheLocks() {
        save(assists(11L, 1), assists(10L, 1));

        InOrder order = inOrder(
                gameWriteGate, gameSideService, advisoryLock, gameService, repository, gameActions, appliedStatsSaves);
        order.verify(gameWriteGate).lockParentsOf(Set.of(GAME_ID));
        order.verify(gameWriteGate).shareLockGames(Set.of(GAME_ID));
        order.verify(gameSideService).getAthletesOfGame(GAME_ID);
        ArgumentCaptor<Collection<String>> names = ArgumentCaptor.captor();
        order.verify(advisoryLock).lock(names.capture());
        assertThat(names.getValue()).containsExactlyInAnyOrder("stats:BASKETBALL:990", "stats:BASKETBALL:989");
        order.verify(gameService).getGames(eq(Set.of(GAME_ID)), any(), any());
        order.verify(appliedStatsSaves).find(REQUEST_ID);
        order.verify(gameActions).require(Set.of(ANY_ROW), game, parentLock, SAVER);
        order.verify(repository).findByAthlete_IdInOrderByAthlete_IdAsc(Set.of(990L, 989L));
        order.verify(repository).saveAll(any());
        order.verify(appliedStatsSaves)
                .flushAndWaitToAdd(REQUEST_ID, new AppliedStatsSave(GAME_ID, 1L, StatCategory.BASKETBALL));
        order.verify(appliedStatsSaves).forgetOldest();
    }

    @Test
    void ownRow_isAskedWithTheRightOnItOrOnEveryRow() {
        save(assists(SAVER.id(), 1));

        verify(gameActions).require(Set.of(OWN_ROW, ANY_ROW), game, parentLock, SAVER);
        verifyNoMoreInteractions(gameActions);
    }

    @Test
    void aGuestsRow_isNobodysOwn() {
        when(gameSideService.getAthletesOfGame(GAME_ID))
                .thenReturn(List.of(athlete(athleteIdOf(10L), Person.guest("Guest", SAVER.id()))));

        assertThat(save(assists(10L, 1))).hasSize(1);

        verify(gameActions).require(Set.of(ANY_ROW), game, parentLock, SAVER);
        verifyNoMoreInteractions(gameActions);
    }

    @Test
    void theRule_isAskedOnce_aboutEveryRow_whenTheOwnRowIsNotAlone() {
        save(rowsForAthletes(200));

        verify(gameActions).require(Set.of(ANY_ROW), game, parentLock, SAVER);
        verifyNoMoreInteractions(gameActions);
    }

    @Test
    void ownRowAllowed_andAnothersRefused_savesNothing() {
        doThrow(new AccessDeniedException("refused"))
                .when(gameActions)
                .require(Set.of(ANY_ROW), game, parentLock, SAVER);

        assertThatThrownBy(() -> save(assists(SAVER.id(), 1), assists(10L, 1)))
                .isInstanceOf(AccessDeniedException.class);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void repeat_answersWithTheStoredRows_andChecksAndPublishesNothing() {
        BasketballStats stored = storedRow(3);
        when(appliedStatsSaves.find(REQUEST_ID))
                .thenReturn(Optional.of(new AppliedStatsSave(GAME_ID, 1L, StatCategory.BASKETBALL)));

        assertThat(save(assists(10L, 5))).containsExactly(stored);

        assertThat(stored.getAssists()).isEqualTo(3);
        verifyNoInteractions(gameStatsService);
        verifyNoInteractions(gameActions);
        verify(repository, never()).saveAll(any());
        verify(appliedStatsSaves, never()).flushAndWaitToAdd(any(), any());
    }

    @Test
    void idThatIsTakenWhileSaving_undoesThisSave_andAnswersInANewTransaction() {
        BasketballStats stored = storedRow(3);
        when(appliedStatsSaves.find(REQUEST_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new AppliedStatsSave(GAME_ID, 1L, StatCategory.BASKETBALL)));
        when(appliedStatsSaves.flushAndWaitToAdd(any(), any())).thenReturn(false);

        assertThat(save(assists(10L, 5))).containsExactly(stored);

        ArgumentCaptor<TransactionStatus> ended = ArgumentCaptor.forClass(TransactionStatus.class);
        verify(transactions, times(2)).getTransaction(any());
        verify(transactions, times(2)).commit(ended.capture());
        assertThat(ended.getAllValues())
                .extracting(TransactionStatus::isRollbackOnly)
                .containsExactly(true, false);
        verify(repository, times(1)).saveAll(any());
        verify(appliedStatsSaves, never()).forgetOldest();
        verifyNoInteractions(gameStatsService);
    }

    static Stream<AppliedStatsSave> savesOfSomethingElse() {
        return Stream.of(
                new AppliedStatsSave(2L, 1L, StatCategory.BASKETBALL),
                new AppliedStatsSave(GAME_ID, 2L, StatCategory.BASKETBALL),
                new AppliedStatsSave(GAME_ID, 1L, StatCategory.TENNIS));
    }

    @ParameterizedTest
    @MethodSource("savesOfSomethingElse")
    void idUsedForSomethingElse_isNotAccepted_beforeTheRightsCheck(AppliedStatsSave applied) {
        when(appliedStatsSaves.find(REQUEST_ID)).thenReturn(Optional.of(applied));

        assertNotAccepted(assists(10L, 1));
        verifyNoInteractions(gameActions, repository);
    }

    @Test
    void gameOfAnotherSport_isNotAccepted() {
        game.setSportType(SportType.TENNIS);

        assertNotAccepted(assists(10L, 1));
        verify(repository, never()).saveAll(any());
    }

    static Stream<Arguments> changesThatEnterNoValue() {
        return Stream.of(
                arguments("no field named", new StatsChange(athleteIdOf(10L), Map.of(), List.of())),
                arguments("a field cleared", clearedAssists(10L)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesThatEnterNoValue")
    void athleteWithoutARow_forWhomNoValueIsEntered_getsNoRow(String shape, StatsChange change) {
        assertThat(save(change, assists(11L, 1)))
                .extracting(row -> row.getAthlete().getId())
                .containsExactly(athleteIdOf(11L));
        verify(gameStatsService).pushChanged(GAME_ID, StatCategory.BASKETBALL);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesThatEnterNoValue")
    void saveThatStoresNoRow_isRecorded_andPublishesNothing(String shape, StatsChange change) {
        assertThat(save(change)).isEmpty();

        verify(appliedStatsSaves)
                .flushAndWaitToAdd(REQUEST_ID, new AppliedStatsSave(GAME_ID, 1L, StatCategory.BASKETBALL));
        verifyNoInteractions(gameStatsService);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesThatEnterNoValue")
    void athleteWithARow_forWhomNoValueIsEntered_isSavedAndPublished(String shape, StatsChange change) {
        BasketballStats stored = storedRow(4);

        assertThat(save(change)).containsExactly(stored);
        verify(gameStatsService).pushChanged(GAME_ID, StatCategory.BASKETBALL);
    }

    @Test
    void zero_isAValue_andGetsARow() {
        assertThat(save(assists(10L, 0)))
                .extracting(BasketballStats::getAssists)
                .containsExactly(0);
    }

    @Test
    void savesInTheSameOrder_whateverTheRequestOrder() {
        assertThat(save(assists(12L, 1), assists(10L, 1), assists(11L, 1)))
                .extracting(row -> row.getAthlete().getId())
                .containsExactly(988L, 989L, 990L);
    }

    @Test
    void twoHundredRows_areSaved() {
        assertThat(save(rowsForAthletes(200))).hasSize(200);
    }

    @Test
    void moreThanTwoHundredRows_areRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(rowsForAthletes(201));
        verifyNothingLockedOrRead();
    }

    @Test
    void noRows_areRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted();
        verifyNothingLockedOrRead();
    }

    @Test
    void anAthleteTwice_isRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(assists(11L, 1), assists(10L, 2), assists(11L, 3));
        verifyNothingLockedOrRead();
    }

    @Test
    void aFieldBothSetAndIncremented_isRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(new StatsChange(
                10L, Map.of("assists", 1), List.of(new StatIncrement("steals", 1), new StatIncrement("assists", 1))));
        verifyNothingLockedOrRead();
    }

    @Test
    void anAthleteOutsideTheGame_isNotAccepted_andNoOtherRowIsSaved() {
        when(gameSideService.getAthletesOfGame(GAME_ID))
                .thenReturn(List.of(athlete(athleteIdOf(12L), Person.ofAccount(12L))));

        assertNotAccepted(assists(12L, 1), assists(11L, 1));
        verify(repository, never()).saveAll(any());
    }

    @Test
    void refusedByTheRule_changesNoRow() {
        BasketballStats stored = storedRow(3);
        refusesAsReadOnly();

        assertThatThrownBy(() -> save(assists(10L, 5))).isInstanceOf(GameReadOnlyException.class);
        assertThat(stored.getAssists()).isEqualTo(3);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void athleteOutsideAnArchivedGame_isReadOnlyFirst() {
        refusesAsReadOnly();
        when(gameSideService.getAthletesOfGame(GAME_ID)).thenReturn(List.of());

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(GameReadOnlyException.class);
    }

    @Test
    void gameThatTheSaverCannotSee_isNotFound_beforeAnyOtherCheck() {
        when(gameService.getGames(any(), any(), any()))
                .thenReturn(Window.from(List.of(), _ -> ScrollPosition.offset(), false));

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(gameActions, repository);
    }

    @Test
    void gameThatChangedItsParentsBeforeTheLock_isAMismatch() {
        Game elsewhere = game();
        LeagueOfGame.setLeagueId(elsewhere, 8L);
        when(gameWriteGate.lockParentsOf(Set.of(GAME_ID))).thenReturn(parentLock(Set.of(), elsewhere));

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(GameParentLockMismatchException.class);
        verifyNoInteractions(gameActions, repository);
    }

    private List<BasketballStats> save(StatsChange... changes) {
        return saver.save(category, new StatsSaveRequest(GAME_ID, REQUEST_ID, List.of(changes)), SAVER);
    }

    private void assertNotAccepted(StatsChange... changes) {
        assertThatThrownBy(() -> save(changes)).isInstanceOf(InvalidRequestException.class);
    }

    private void verifyNothingLockedOrRead() {
        verifyNoInteractions(gameWriteGate, advisoryLock, gameService, gameActions, repository);
    }

    private void refusesAsReadOnly() {
        doThrow(new GameReadOnlyException()).when(gameActions).require(any(), any(), any(), any());
    }

    private BasketballStats storedRow(int assists) {
        BasketballStats row = new BasketballStats();
        row.setId(100L);
        row.setAthlete(athlete(990L, Person.ofAccount(10L)));
        row.setAssists(assists);
        when(repository.findByAthlete_IdInOrderByAthlete_IdAsc(Set.of(990L))).thenReturn(List.of(row));
        return row;
    }

    private static StatsChange[] rowsForAthletes(int count) {
        return LongStream.rangeClosed(1, count)
                .mapToObj(userId -> assists(userId, 1))
                .toArray(StatsChange[]::new);
    }

    private static StatsChange assists(long userId, int assists) {
        return new StatsChange(athleteIdOf(userId), Map.of("assists", assists), List.of());
    }

    private static StatsChange clearedAssists(long userId) {
        return new StatsChange(athleteIdOf(userId), Collections.singletonMap("assists", null), List.of());
    }

    private static Game game() {
        Game game = new Game();
        game.setId(GAME_ID);
        LeagueOfGame.setLeagueId(game, 7L);
        game.setSportType(SportType.BASKETBALL);
        game.setVisibility(GameVisibility.PUBLIC);
        return game;
    }

    private static long athleteIdOf(long userId) {
        return 1000 - userId;
    }

    private static GameAthlete athlete(long id, Person person) {
        GameSide side = new GameSide();
        side.setGame(game());
        GameAthlete athlete = new GameAthlete(side, person);
        ReflectionTestUtils.setField(athlete, "id", id);
        return athlete;
    }
}
