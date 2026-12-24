package com.wilton.playground.statistic.service.impl;

import static com.wilton.playground.core.service.GameParentLocks.parentLock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameOwnershipResolver.GameOwnership;
import com.wilton.playground.core.service.GameParticipantService;
import com.wilton.playground.core.service.GameParticipantUserIdResolver;
import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.statistic.domain.basketball.BasketballStats;
import com.wilton.playground.statistic.exception.StatsNotAcceptedException;
import com.wilton.playground.statistic.repository.AppliedStatsSaves;
import com.wilton.playground.statistic.repository.AppliedStatsSaves.AppliedStatsSave;
import com.wilton.playground.statistic.repository.BasketballStatsRepository;
import com.wilton.playground.statistic.service.dto.RefusedStatChange;
import com.wilton.playground.statistic.service.dto.StatIncrement;
import com.wilton.playground.statistic.service.dto.StatsChange;
import com.wilton.playground.statistic.service.dto.StatsSaveRequest;
import com.wilton.playground.statistic.service.dto.StatsSaveResult;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class StatisticSaverTest {

    private static final long GAME_ID = 1L;
    private static final UUID REQUEST_ID = UUID.randomUUID();

    private final BasketballStatsRepository repository = mock(BasketballStatsRepository.class);
    private final GameService gameService = mock(GameService.class);
    private final GameParticipantService participants = mock(GameParticipantService.class);
    private final PlaygroundUserRepository users = mock(PlaygroundUserRepository.class);
    private final PermissionService permissions = mock(PermissionService.class);
    private final GameParticipantUserIdResolver participantIds = mock(GameParticipantUserIdResolver.class);
    private final GameOwnershipResolver ownership = mock(GameOwnershipResolver.class);
    private final GameWriteGate gameWriteGate = mock(GameWriteGate.class);
    private final GameResultPresence results = mock(GameResultPresence.class);
    private final AdvisoryLock advisoryLock = mock(AdvisoryLock.class);
    private final AppliedStatsSaves appliedStatsSaves = mock(AppliedStatsSaves.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final List<List<BasketballStats>> published = new ArrayList<>();
    private final Game game = game();

    private final StatisticCategory<BasketballStats> category =
            new StatisticCategory<>("basketball-stats", SportType.BASKETBALL, BasketballStats.SHEET, repository);

    private final StatisticSaver saver = new StatisticSaver(
            gameService,
            participants,
            users,
            permissions,
            participantIds,
            ownership,
            new GamePermissionPrincipals(_ -> new GroupAccess(Set.of(), Set.of()), _ -> Set.of()),
            gameWriteGate,
            results,
            advisoryLock,
            appliedStatsSaves,
            transactions);

    @BeforeEach
    void aWritableGameWithEveryoneInIt() {
        when(transactions.getTransaction(any())).thenAnswer(_ -> new SimpleTransactionStatus());
        when(appliedStatsSaves.flushAndWaitToAdd(any(), any())).thenReturn(true);
        when(gameWriteGate.lockParentsOf(Set.of(GAME_ID))).thenReturn(parentLock(Set.of(), game));
        when(gameService.getGames(eq(Set.of(GAME_ID)), any(Scrollable.class), any(PlaygroundPrincipal.class), any()))
                .thenReturn(Window.from(List.of(game), _ -> ScrollPosition.offset(), false));
        when(participants.areUsersInGame(any(), eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenAnswer(call -> call.<Set<Long>>getArgument(0).stream()
                        .collect(Collectors.toMap(Function.identity(), _ -> true)));
        when(participantIds.resolveParticipantUserIds(GAME_ID)).thenReturn(Set.of(10L));
        when(ownership.resolve(GAME_ID)).thenReturn(new GameOwnership(1L, List.of()));
        when(users.getReferenceById(any())).thenAnswer(call -> user(call.getArgument(0)));
        when(repository.saveAll(any())).thenAnswer(call -> call.getArgument(0));
        permits(true);
    }

    @Test
    void locksInOneOrder_andReadsTheRowsBehindTheLocks() {
        save(assists(11L, 1), assists(10L, 1));

        InOrder order =
                inOrder(gameWriteGate, results, advisoryLock, gameService, repository, permissions, appliedStatsSaves);
        order.verify(gameWriteGate).lockParentsOf(Set.of(GAME_ID));
        order.verify(gameWriteGate).shareLockGames(Set.of(GAME_ID));
        order.verify(results).gameIdsWithResult(Set.of(GAME_ID));
        order.verify(advisoryLock).lock(List.of("stats:basketball-stats:1:10", "stats:basketball-stats:1:11"));
        order.verify(gameService).getGames(eq(Set.of(GAME_ID)), any(), any(), any());
        order.verify(appliedStatsSaves).find(REQUEST_ID);
        order.verify(repository).findByGame_IdAndUser_IdInOrderByUser_IdAsc(GAME_ID, List.of(10L, 11L));
        order.verify(permissions, times(2))
                .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
        order.verify(repository).saveAll(any());
        order.verify(appliedStatsSaves)
                .flushAndWaitToAdd(REQUEST_ID, new AppliedStatsSave(GAME_ID, 1L, "basketball-stats", List.of()));
        order.verify(appliedStatsSaves).forgetOldest();
    }

    @Test
    void repeat_answersWithTheStoredRowsAndRefusals_andChecksAndPublishesNothing() {
        archived();
        permits(false);
        BasketballStats stored = storedRow(3);
        when(appliedStatsSaves.find(REQUEST_ID))
                .thenReturn(Optional.of(new AppliedStatsSave(GAME_ID, 1L, "basketball-stats", List.of("10:assists"))));

        StatsSaveResult<BasketballStats> result = saveAll(assists(10L, 5));

        assertThat(result.rows()).containsExactly(stored);
        assertThat(result.refused()).containsExactly(new RefusedStatChange(10L, "assists"));
        assertThat(stored.getAssists()).isEqualTo(3);
        assertThat(published).isEmpty();
        verifyNoInteractions(permissions);
        verify(repository, never()).saveAll(any());
        verify(appliedStatsSaves, never()).flushAndWaitToAdd(any(), any());
    }

    @Test
    void idThatIsTakenWhileSaving_undoesThisSave_andAnswersInANewTransaction() {
        BasketballStats stored = storedRow(3);
        when(appliedStatsSaves.find(REQUEST_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new AppliedStatsSave(GAME_ID, 1L, "basketball-stats", List.of())));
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
        assertThat(published).isEmpty();
    }

    @Test
    void refusedFieldInARowThatThenBreaksARule_isNotAccepted_andNothingIsSaved() {
        BasketballStats stored = storedRow(0);
        BasketballStats.SHEET.field("twoPointersMade").write(stored, 4);
        BasketballStats.SHEET.field("twoPointersAttempted").write(stored, 5);
        StatsChange change = new StatsChange(
                10L,
                Map.of("twoPointersMade", 6, "twoPointersAttempted", 6),
                List.of(),
                Map.of("twoPointersMade", 4, "twoPointersAttempted", 3));

        assertNotAccepted(change);
        verify(repository, never()).saveAll(any());
        verify(appliedStatsSaves, never()).flushAndWaitToAdd(any(), any());
    }

    static Stream<AppliedStatsSave> savesOfSomethingElse() {
        return Stream.of(
                new AppliedStatsSave(2L, 1L, "basketball-stats", List.of()),
                new AppliedStatsSave(GAME_ID, 2L, "basketball-stats", List.of()),
                new AppliedStatsSave(GAME_ID, 1L, "tennis-stats", List.of()));
    }

    @ParameterizedTest
    @MethodSource("savesOfSomethingElse")
    void idUsedForSomethingElse_isNotAccepted_beforeTheRightsCheck(AppliedStatsSave applied) {
        when(appliedStatsSaves.find(REQUEST_ID)).thenReturn(Optional.of(applied));

        assertNotAccepted(assists(10L, 1));
        verifyNoInteractions(permissions, repository);
    }

    @Test
    void gameOfAnotherSport_isNotAccepted() {
        game.setSportType(SportType.TENNIS);

        assertNotAccepted(assists(10L, 1));
        verify(repository, never()).saveAll(any());
    }

    static Stream<Arguments> changesThatEnterNoValue() {
        return Stream.of(
                arguments("every field refused", refusedAssists(10L), List.of("10:assists")),
                arguments("no field named", new StatsChange(10L, Map.of(), List.of(), Map.of()), List.of()),
                arguments("a field cleared", clearedAssists(10L), List.of()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesThatEnterNoValue")
    void playerWithoutARow_forWhomNoValueIsEntered_getsNoRow(String shape, StatsChange change, List<String> refused) {
        StatsSaveResult<BasketballStats> result = saveAll(change, assists(11L, 1));

        assertThat(result.rows()).extracting(row -> row.getUser().getId()).containsExactly(11L);
        assertThat(result.refused())
                .extracting(field -> field.userId() + ":" + field.field())
                .containsExactlyElementsOf(refused);
        assertThat(published).containsExactly(result.rows());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesThatEnterNoValue")
    void saveThatStoresNoRow_isRecorded_andPublishesNothing(String shape, StatsChange change, List<String> refused) {
        assertThat(saveAll(change).rows()).isEmpty();

        verify(appliedStatsSaves)
                .flushAndWaitToAdd(REQUEST_ID, new AppliedStatsSave(GAME_ID, 1L, "basketball-stats", refused));
        assertThat(published).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changesThatEnterNoValue")
    void playerWithARow_forWhomNoValueIsEntered_isSavedAndPublished(
            String shape, StatsChange change, List<String> refused) {
        BasketballStats stored = storedRow(4);

        assertThat(save(change)).containsExactly(stored);
        assertThat(published).containsExactly(List.of(stored));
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
                .extracting(row -> row.getUser().getId())
                .containsExactly(10L, 11L, 12L);
    }

    @Test
    void twoHundredRows_areSaved() {
        assertThat(save(rowsForPlayers(200))).hasSize(200);
    }

    @Test
    void moreThanTwoHundredRows_areRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(rowsForPlayers(201));
        verifyNothingLockedOrRead();
    }

    @Test
    void noRows_areRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted();
        verifyNothingLockedOrRead();
    }

    @Test
    void aPlayerTwice_isRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(assists(11L, 1), assists(10L, 2), assists(11L, 3));
        verifyNothingLockedOrRead();
    }

    @Test
    void aFieldBothSetAndIncremented_isRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(new StatsChange(
                10L,
                Map.of("assists", 1),
                List.of(new StatIncrement("steals", 1), new StatIncrement("assists", 1)),
                Map.of()));
        verifyNothingLockedOrRead();
    }

    @Test
    void anExpectedValueOfAFieldThatIsNotSet_isRefusedBeforeAnythingIsLockedOrRead() {
        assertNotAccepted(new StatsChange(10L, Map.of("steals", 1), List.of(), Map.of("assists", 1)));
        verifyNothingLockedOrRead();
    }

    @Test
    void aPlayerOutsideTheGame_isNotAccepted_andNoOtherRowIsSaved() {
        when(participants.areUsersInGame(any(), eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(Map.of(12L, true, 11L, false));

        assertNotAccepted(assists(12L, 1), assists(11L, 1));
        verify(repository, never()).saveAll(any());
    }

    @Test
    void theRightsCheck_knowsWhetherTheGameHasAResult() {
        when(results.gameIdsWithResult(Set.of(GAME_ID))).thenReturn(Set.of(GAME_ID));

        save(assists(10L, 1));

        ArgumentCaptor<PermissionActionsOnResource> check = ArgumentCaptor.forClass(PermissionActionsOnResource.class);
        verify(permissions).hasPermission(any(PermissionPrincipal.class), check.capture());
        assertThat(check.getValue().getResource().getAttributes())
                .containsKeys(
                        "game_owner_id", "game_editor_ids", "game_participant_ids", "game_status", "stat_entry_mode");
        assertThat(check.getValue()
                        .getResource()
                        .getAttributes()
                        .get("game_result_reported")
                        .getAttributeValue()
                        .toValue()
                        .getBoolValue())
                .isTrue();
    }

    @Test
    void archivedGame_withTheRight_isReadOnly_andChangesNoRow() {
        archived();
        BasketballStats stored = storedRow(3);

        assertThatThrownBy(() -> save(assists(10L, 5))).isInstanceOf(GameReadOnlyException.class);
        assertThat(stored.getAssists()).isEqualTo(3);
        verify(repository, never()).saveAll(any());
    }

    @Test
    void archivedGame_withoutTheRight_isNotAllowed() {
        archived();
        permits(false);

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void playerOutsideAnArchivedGame_isReadOnlyFirst() {
        archived();
        when(participants.areUsersInGame(any(), eq(GAME_ID), any(PlaygroundPrincipal.class)))
                .thenReturn(Map.of(10L, false));

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(GameReadOnlyException.class);
    }

    @Test
    void gameThatTheSaverCannotSee_isNotFound_beforeAnyOtherCheck() {
        archived();
        when(gameService.getGames(any(), any(), any(), any()))
                .thenReturn(Window.from(List.of(), _ -> ScrollPosition.offset(), false));

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(permissions, repository);
    }

    @Test
    void gameThatChangedItsParentsBeforeTheLock_isAMismatch() {
        Game elsewhere = game();
        elsewhere.setLeagueId(8L);
        when(gameWriteGate.lockParentsOf(Set.of(GAME_ID))).thenReturn(parentLock(Set.of(), elsewhere));

        assertThatThrownBy(() -> save(assists(10L, 1))).isInstanceOf(GameParentLockMismatchException.class);
        verifyNoInteractions(permissions, repository);
    }

    private List<BasketballStats> save(StatsChange... changes) {
        return saveAll(changes).rows();
    }

    private StatsSaveResult<BasketballStats> saveAll(StatsChange... changes) {
        return saver.save(
                category,
                new StatsSaveRequest(GAME_ID, REQUEST_ID, List.of(changes)),
                TestConstants.principal(1L),
                null,
                published::add);
    }

    private void assertNotAccepted(StatsChange... changes) {
        assertThatThrownBy(() -> save(changes)).isInstanceOf(StatsNotAcceptedException.class);
    }

    private void verifyNothingLockedOrRead() {
        verifyNoInteractions(gameWriteGate, advisoryLock, results, gameService, repository);
    }

    private void archived() {
        when(gameWriteGate.lockParentsOf(Set.of(GAME_ID))).thenReturn(parentLock(Set.of(GAME_ID), game));
    }

    private void permits(boolean permitted) {
        when(permissions.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(
                        Map.of(PlaygroundResourceAction.CREATE, permitted, PlaygroundResourceAction.UPDATE, permitted));
    }

    private BasketballStats storedRow(int assists) {
        BasketballStats row = new BasketballStats();
        row.setId(100L);
        row.setGame(game);
        row.setUser(user(10L));
        row.setAssists(assists);
        when(repository.findByGame_IdAndUser_IdInOrderByUser_IdAsc(GAME_ID, List.of(10L)))
                .thenReturn(List.of(row));
        return row;
    }

    private static StatsChange[] rowsForPlayers(int count) {
        return LongStream.rangeClosed(1, count)
                .mapToObj(userId -> assists(userId, 1))
                .toArray(StatsChange[]::new);
    }

    private static StatsChange assists(long userId, int assists) {
        return new StatsChange(userId, Map.of("assists", assists), List.of(), Map.of());
    }

    private static StatsChange refusedAssists(long userId) {
        return new StatsChange(userId, Map.of("assists", 5), List.of(), Map.of("assists", 3));
    }

    private static StatsChange clearedAssists(long userId) {
        return new StatsChange(userId, Collections.singletonMap("assists", null), List.of(), Map.of());
    }

    private static Game game() {
        Game game = new Game();
        game.setId(GAME_ID);
        game.setLeagueId(7L);
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(GameStatus.IN_PROGRESS);
        game.setVisibility(GameVisibility.PUBLIC);
        game.setStatEntryMode(StatEntryMode.OPEN);
        return game;
    }

    private static PlaygroundUser user(Long id) {
        PlaygroundUser user = new PlaygroundUser();
        user.setId(id);
        return user;
    }
}
