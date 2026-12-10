package com.wilton.playground.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.GameReadOnlyException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.exception.GameParentLockMismatchException;
import com.wilton.playground.core.repository.GameParentRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup.ArchivedParents;
import com.wilton.playground.core.service.GameWriteGate.GameParent;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class GameWriteGateTest {

    @Mock
    private GameRepository gameRepository;

    @Mock
    private GameParentArchiveLookup lookup;

    private GameWriteGate gate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gate = new GameWriteGate(gameRepository, lookup);
    }

    @Nested
    class LockParentsOf {

        @Test
        void lockParentsOf_emptyInput_noQueryNoLock() {
            GameParentLock lock = gate.lockParentsOf(List.of());

            assertThat(lock.parentsByGameId()).isEmpty();
            assertThat(lock.readOnlyGameIds()).isEmpty();
            verifyNoInteractions(gameRepository, lookup);
        }

        /** An entity load before the caller's locked load would leave a managed Game with pre-lock state. */
        @Test
        void lockParentsOf_readsParentColumnsOnly_neverLoadsAGame() {
            when(gameRepository.findParentsByIdIn(List.of(1L))).thenReturn(List.of(row(1L, 10L, null)));
            when(lookup.lockArchived(Set.of(10L), Set.of())).thenReturn(new ArchivedParents(Set.of(), Set.of()));

            gate.lockParentsOf(List.of(1L));

            verify(gameRepository).findParentsByIdIn(List.of(1L));
            verify(gameRepository, never()).findById(any());
            verify(gameRepository, never()).findAllById(any());
            verify(gameRepository, never()).findWithLockById(any());
            verify(gameRepository, never()).findWithLockByIdInOrderByIdAsc(any());
        }

        @Test
        void lockParentsOf_locksTheParentsOfTheGames_andMarksTheReadOnlyOnes() {
            List<Long> ids = List.of(1L, 2L, 3L, 4L);
            when(gameRepository.findParentsByIdIn(ids))
                    .thenReturn(
                            List.of(row(1L, 10L, null), row(2L, 11L, null), row(3L, null, 5L), row(4L, null, null)));
            when(lookup.lockArchived(Set.of(10L, 11L), Set.of(5L)))
                    .thenReturn(new ArchivedParents(Set.of(11L), Set.of()));

            GameParentLock lock = gate.lockParentsOf(ids);

            assertThat(lock.parentsByGameId())
                    .containsExactlyInAnyOrderEntriesOf(Map.of(
                            1L, new GameParent(10L, null),
                            2L, new GameParent(11L, null),
                            3L, new GameParent(null, 5L),
                            4L, new GameParent(null, null)));
            assertThat(lock.readOnlyGameIds()).containsExactly(2L);
            InOrder order = inOrder(gameRepository, lookup);
            order.verify(gameRepository).findParentsByIdIn(ids);
            order.verify(lookup).lockArchived(Set.of(10L, 11L), Set.of(5L));
        }
    }

    @Nested
    class ParentLock {

        @Test
        void parentLock_requireCovers_gameNotPreRead_throwsMismatch() {
            GameParentLock lock = new GameParentLock(Map.of(1L, new GameParent(10L, null)), Set.of());

            assertThatThrownBy(() -> lock.requireCovers(leagueGame(2L, 10L)))
                    .isInstanceOf(GameParentLockMismatchException.class)
                    .hasMessage("Game 2 is not in the parent lock taken for it");
        }

        @Test
        void parentLock_requireCovers_loadedLeagueDiffersFromThePreRead_throwsMismatch() {
            GameParentLock lock = new GameParentLock(Map.of(1L, new GameParent(10L, null)), Set.of());

            assertThatThrownBy(() -> lock.requireCovers(leagueGame(1L, 11L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            assertThatCode(() -> lock.requireCovers(leagueGame(1L, 10L))).doesNotThrowAnyException();
        }

        @Test
        void parentLock_requireCovers_loadedGroupDiffersFromThePreRead_throwsMismatch() {
            GameParentLock lock = new GameParentLock(Map.of(1L, new GameParent(null, 5L)), Set.of());

            assertThatThrownBy(() -> lock.requireCovers(groupGame(1L, 6L)))
                    .isInstanceOf(GameParentLockMismatchException.class);
            assertThatCode(() -> lock.requireCovers(groupGame(1L, 5L))).doesNotThrowAnyException();
        }

        @Test
        void parentLock_requireWritable_readOnlyAndRefusedKind_throwsGameReadOnlyWithItsId_writablePasses() {
            GameParentLock lock = new GameParentLock(
                    Map.of(1L, new GameParent(10L, null), 2L, new GameParent(11L, null)), Set.of(1L));

            assertThatThrownBy(() -> lock.requireWritable(1L, GameWriteKind.START))
                    .isInstanceOf(GameReadOnlyException.class)
                    .hasMessage("Game 1 is read-only: its league or group is archived")
                    .extracting(e -> ((GameReadOnlyException) e).getGameId())
                    .isEqualTo(1L);
            assertThatCode(() -> lock.requireWritable(2L, GameWriteKind.START)).doesNotThrowAnyException();
        }

        @Test
        void parentLock_requireWritable_batch_namesTheLowestReadOnlyGame() {
            GameParentLock lock = new GameParentLock(
                    Map.of(
                            7L, new GameParent(10L, null),
                            3L, new GameParent(11L, null),
                            5L, new GameParent(11L, null)),
                    Set.of(3L, 5L));
            Map<Long, Set<GameWriteKind>> kindsByGameId = Map.of(
                    7L, Set.of(GameWriteKind.SCORES),
                    3L, Set.of(GameWriteKind.SCORES),
                    5L, Set.of(GameWriteKind.ROSTER));

            assertThatThrownBy(() -> lock.requireWritable(kindsByGameId))
                    .isInstanceOf(GameReadOnlyException.class)
                    .extracting(e -> ((GameReadOnlyException) e).getGameId())
                    .isEqualTo(3L);
        }

        @Test
        void standaloneGameIds_excludesLeagueAndGroupGames() {
            GameParentLock lock = new GameParentLock(
                    Map.of(
                            1L, new GameParent(10L, null),
                            2L, new GameParent(null, null),
                            3L, new GameParent(null, 5L),
                            4L, new GameParent(null, null)),
                    Set.of(1L));

            assertThat(lock.standaloneGameIds()).containsExactlyInAnyOrder(2L, 4L);
        }
    }

    @Nested
    class ShareLockGames {

        @Test
        void shareLockGames_empty_runsNoQuery() {
            gate.shareLockGames(List.of());

            verifyNoInteractions(gameRepository, lookup);
        }

        @Test
        void shareLockGames_locksThroughTheShareQuery() {
            Set<Long> ids = Set.of(2L, 1L);

            gate.shareLockGames(ids);

            verify(gameRepository).findWithShareLockByIdInOrderByIdAsc(ids);
            verifyNoMoreInteractions(gameRepository);
            verifyNoInteractions(lookup);
        }
    }

    @Test
    void refusedWhenParentArchived_holdsEveryKind() {
        assertThat(GameWriteGate.REFUSED_WHEN_PARENT_ARCHIVED).isEqualTo(EnumSet.allOf(GameWriteKind.class));
    }

    @Nested
    class ReadOnlyGameIds {

        @Test
        void readOnlyGameIds_readsUnlocked_andSkipsTheLookupWhenNoGameHasAParent() {
            when(lookup.archived(Set.of(10L, 11L), Set.of())).thenReturn(new ArchivedParents(Set.of(11L), Set.of()));

            assertThat(gate.readOnlyGameIds(List.of(leagueGame(1L, 10L), leagueGame(2L, 11L), leagueGame(3L, null))))
                    .containsExactly(2L);
            assertThat(gate.readOnlyGameIds(List.of(leagueGame(3L, null)))).isEmpty();

            verify(lookup).archived(Set.of(10L, 11L), Set.of());
            verify(lookup, never()).lockArchived(any(), any());
            verifyNoMoreInteractions(lookup);
            verifyNoInteractions(gameRepository);
        }
    }

    private static Game leagueGame(Long id, Long leagueId) {
        Game game = new Game();
        game.setId(id);
        game.setLeagueId(leagueId);
        return game;
    }

    private static Game groupGame(Long id, Long groupId) {
        Game game = new Game();
        game.setId(id);
        game.setGroupId(groupId);
        return game;
    }

    private static GameParentRow row(Long id, Long leagueId, Long groupId) {
        return new GameParentRow() {
            @Override
            public Long getId() {
                return id;
            }

            @Override
            public Long getLeagueId() {
                return leagueId;
            }

            @Override
            public Long getGroupId() {
                return groupId;
            }
        };
    }
}
