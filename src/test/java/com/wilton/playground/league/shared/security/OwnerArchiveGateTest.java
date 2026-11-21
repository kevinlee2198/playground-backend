package com.wilton.playground.league.shared.security;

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

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup.ArchivedParents;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.OwnerArchiveGate.GameLeagueLock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class OwnerArchiveGateTest {

    private static final Long OWNER_ID = 100L;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GameRepository gameRepository;

    private OwnerArchiveGate gate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gate = new OwnerArchiveGate(leagueRepository, groupRepository, gameRepository);
    }

    @Test
    void lockArchived_returnsTheLockedRowsAnswer() {
        when(leagueRepository.lockArchivedForShare(1L)).thenReturn(Optional.of(true));
        when(leagueRepository.lockArchivedForShare(2L)).thenReturn(Optional.of(false));
        when(leagueRepository.lockArchivedForShare(3L)).thenReturn(Optional.empty());
        when(groupRepository.lockArchivedForShare(1L)).thenReturn(Optional.of(true));
        when(groupRepository.lockArchivedForShare(2L)).thenReturn(Optional.of(false));
        when(groupRepository.lockArchivedForShare(3L)).thenReturn(Optional.empty());

        assertThat(gate.lockArchived(OwnerType.LEAGUE, 1L)).isTrue();
        assertThat(gate.lockArchived(OwnerType.LEAGUE, 2L)).isFalse();
        assertThat(gate.lockArchived(OwnerType.LEAGUE, 3L)).isFalse();
        assertThat(gate.lockArchived(OwnerType.GROUP, 1L)).isTrue();
        assertThat(gate.lockArchived(OwnerType.GROUP, 2L)).isFalse();
        assertThat(gate.lockArchived(OwnerType.GROUP, 3L)).isFalse();
    }

    @Test
    void lockLeagueOfGame_leagueGame_locksItsLeague() {
        when(gameRepository.findLeagueIdById(5L)).thenReturn(Optional.of(10L));
        when(leagueRepository.lockArchivedForShare(10L)).thenReturn(Optional.of(true));

        GameLeagueLock lock = gate.lockLeagueOfGame(5L);

        assertThat(lock).isEqualTo(new GameLeagueLock(10L, true));
        verify(leagueRepository).lockArchivedForShare(10L);
        verifyNoInteractions(groupRepository);
    }

    @Test
    void lockLeagueOfGame_casualOrMissingGame_takesNoLock_returnsNone() {
        when(gameRepository.findLeagueIdById(5L)).thenReturn(Optional.empty());

        assertThat(gate.lockLeagueOfGame(5L)).isSameAs(GameLeagueLock.NONE);
        verify(gameRepository).findLeagueIdById(5L);
        verify(leagueRepository, never()).lockArchivedForShare(any());
        verifyNoInteractions(groupRepository);
    }

    /** An entity load before the caller's findWithLockById would let the locked read return pre-lock state. */
    @Test
    void lockLeagueOfGame_readsTheLeagueIdOnly_neverLoadsTheGame() {
        when(gameRepository.findLeagueIdById(5L)).thenReturn(Optional.of(10L));
        when(leagueRepository.lockArchivedForShare(10L)).thenReturn(Optional.of(false));

        assertThat(gate.lockLeagueOfGame(5L)).isEqualTo(new GameLeagueLock(10L, false));

        verify(gameRepository).findLeagueIdById(5L);
        verify(gameRepository, never()).findById(any());
        verify(gameRepository, never()).findWithLockById(any());
        verifyNoMoreInteractions(gameRepository);
    }

    @Test
    void gameLeagueLock_requireLockedFor_otherLeague_throwsIllegalState() {
        Game otherLeagueGame = new Game();
        otherLeagueGame.setId(5L);
        otherLeagueGame.setLeagueId(11L);
        Game casualGame = new Game();
        casualGame.setId(6L);

        assertThatThrownBy(() -> new GameLeagueLock(10L, false).requireLockedFor(otherLeagueGame))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Game 5 is not in the league locked for it");
        assertThatThrownBy(() -> GameLeagueLock.NONE.requireLockedFor(otherLeagueGame))
                .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> GameLeagueLock.NONE.requireLockedFor(casualGame)).doesNotThrowAnyException();
        assertThatCode(() -> new GameLeagueLock(11L, true).requireLockedFor(otherLeagueGame))
                .doesNotThrowAnyException();
    }

    @Test
    void archivedLeague_throwsLeagueArchived() {
        when(leagueRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> gate.requireNotArchived(OwnerType.LEAGUE, OWNER_ID))
                .isInstanceOf(LeagueArchivedException.class)
                .hasMessage("League 100 is archived");
        verifyNoInteractions(groupRepository);
    }

    @Test
    void archivedGroup_throwsGroupArchived() {
        when(groupRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> gate.requireNotArchived(OwnerType.GROUP, OWNER_ID))
                .isInstanceOf(GroupArchivedException.class)
                .hasMessage("Group 100 is archived");
        verifyNoInteractions(leagueRepository);
    }

    @Test
    void archivedIds_queriesOncePerOwnerType_emptyInputNoQuery() {
        Set<Long> ids = Set.of(1L, 2L, 3L);
        when(leagueRepository.findIdsByIdInAndStatus(ids, LeagueStatus.ARCHIVED))
                .thenReturn(Set.of(2L));
        when(groupRepository.findIdsByIdInAndStatus(ids, GroupStatus.ARCHIVED)).thenReturn(Set.of(3L));

        assertThat(gate.archivedIds(OwnerType.LEAGUE, ids)).containsExactly(2L);
        assertThat(gate.archivedIds(OwnerType.GROUP, ids)).containsExactly(3L);
        assertThat(gate.archivedIds(OwnerType.LEAGUE, Set.of())).isEmpty();
        assertThat(gate.archivedIds(OwnerType.GROUP, List.of())).isEmpty();

        verify(leagueRepository).findIdsByIdInAndStatus(ids, LeagueStatus.ARCHIVED);
        verify(groupRepository).findIdsByIdInAndStatus(ids, GroupStatus.ARCHIVED);
        verifyNoMoreInteractions(leagueRepository, groupRepository);
    }

    @Nested
    class GameParentLookup {

        @Test
        void gameParentLookup_lockArchived_locksEachLeagueInAscendingIdOrder_andReturnsTheArchivedOnes() {
            when(leagueRepository.lockArchivedForShare(3L)).thenReturn(Optional.of(false));
            when(leagueRepository.lockArchivedForShare(7L)).thenReturn(Optional.of(true));
            when(leagueRepository.lockArchivedForShare(9L)).thenReturn(Optional.of(false));

            // Iterates 9, 3, 7 on every run, so an unsorted loop always locks 9 first.
            ArchivedParents archived = gate.lockArchived(new LinkedHashSet<>(List.of(9L, 3L, 7L)), Set.of());

            assertThat(archived.leagueIds()).containsExactly(7L);
            InOrder order = inOrder(leagueRepository);
            order.verify(leagueRepository).lockArchivedForShare(3L);
            order.verify(leagueRepository).lockArchivedForShare(7L);
            order.verify(leagueRepository).lockArchivedForShare(9L);
        }

        @Test
        void gameParentLookup_lockArchived_locksLeaguesThenGroups_eachInAscendingIdOrder() {
            when(leagueRepository.lockArchivedForShare(3L)).thenReturn(Optional.of(false));
            when(leagueRepository.lockArchivedForShare(7L)).thenReturn(Optional.of(true));
            when(groupRepository.lockArchivedForShare(2L)).thenReturn(Optional.of(true));
            when(groupRepository.lockArchivedForShare(5L)).thenReturn(Optional.of(false));

            // Iterates 7, 3 and 5, 2 on every run, so an unsorted loop always locks the higher id first.
            ArchivedParents archived =
                    gate.lockArchived(new LinkedHashSet<>(List.of(7L, 3L)), new LinkedHashSet<>(List.of(5L, 2L)));

            assertThat(archived.leagueIds()).containsExactly(7L);
            assertThat(archived.groupIds()).containsExactly(2L);
            InOrder order = inOrder(leagueRepository, groupRepository);
            order.verify(leagueRepository).lockArchivedForShare(3L);
            order.verify(leagueRepository).lockArchivedForShare(7L);
            order.verify(groupRepository).lockArchivedForShare(2L);
            order.verify(groupRepository).lockArchivedForShare(5L);
        }

        @Test
        void gameParentLookup_archived_readsGroupsWithoutALock() {
            Set<Long> groupIds = Set.of(4L, 5L);
            when(groupRepository.findIdsByIdInAndStatus(groupIds, GroupStatus.ARCHIVED))
                    .thenReturn(Set.of(5L));

            ArchivedParents archived = gate.archived(Set.of(), groupIds);

            assertThat(archived.groupIds()).containsExactly(5L);
            assertThat(archived.leagueIds()).isEmpty();
            verify(groupRepository, never()).lockArchivedForShare(any());
            verifyNoInteractions(leagueRepository);
        }

        @Test
        void gameParentLookup_archived_readsLeaguesWithoutALock() {
            Set<Long> leagueIds = Set.of(1L, 2L);
            when(leagueRepository.findIdsByIdInAndStatus(leagueIds, LeagueStatus.ARCHIVED))
                    .thenReturn(Set.of(2L));

            ArchivedParents archived = gate.archived(leagueIds, Set.of());

            assertThat(archived.leagueIds()).containsExactly(2L);
            assertThat(archived.groupIds()).isEmpty();
            verify(leagueRepository, never()).lockArchivedForShare(any());
            verifyNoInteractions(groupRepository);
        }
    }

    @Test
    void active_orMissing_passes() {
        when(leagueRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.of(false));
        when(groupRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.empty());

        assertThatCode(() -> gate.requireNotArchived(OwnerType.LEAGUE, OWNER_ID))
                .doesNotThrowAnyException();
        assertThatCode(() -> gate.requireNotArchived(OwnerType.GROUP, OWNER_ID)).doesNotThrowAnyException();
        verify(leagueRepository).lockArchivedForShare(OWNER_ID);
        verify(groupRepository).lockArchivedForShare(OWNER_ID);
    }
}
