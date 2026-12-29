package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameParentArchiveLookup.ArchivedParents;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.CommunityRepository;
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
    private CommunityRepository communityRepository;

    @Mock
    private GameRepository gameRepository;

    private OwnerArchiveGate gate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gate = new OwnerArchiveGate(communityRepository, gameRepository);
    }

    @Test
    void lockArchived_returnsTheLockedRowsAnswer() {
        when(communityRepository.lockArchivedForShare(1L)).thenReturn(Optional.of(true));
        when(communityRepository.lockArchivedForShare(2L)).thenReturn(Optional.of(false));
        when(communityRepository.lockArchivedForShare(3L)).thenReturn(Optional.empty());

        assertThat(gate.lockArchived(1L)).isTrue();
        assertThat(gate.lockArchived(2L)).isFalse();
        assertThat(gate.lockArchived(3L)).isFalse();
    }

    @Test
    void lockLeagueOfGame_leagueGame_locksItsLeague() {
        when(gameRepository.findLeagueIdById(5L)).thenReturn(Optional.of(10L));
        when(communityRepository.lockArchivedForShare(10L)).thenReturn(Optional.of(true));

        GameLeagueLock lock = gate.lockLeagueOfGame(5L);

        assertThat(lock).isEqualTo(new GameLeagueLock(10L, true));
        verify(communityRepository).lockArchivedForShare(10L);
    }

    @Test
    void lockLeagueOfGame_casualOrMissingGame_takesNoLock_returnsNone() {
        when(gameRepository.findLeagueIdById(5L)).thenReturn(Optional.empty());

        assertThat(gate.lockLeagueOfGame(5L)).isSameAs(GameLeagueLock.NONE);
        verify(gameRepository).findLeagueIdById(5L);
        verify(communityRepository, never()).lockArchivedForShare(any());
    }

    /** An entity load before the caller's findWithLockById would let the locked read return pre-lock state. */
    @Test
    void lockLeagueOfGame_readsTheLeagueIdOnly_neverLoadsTheGame() {
        when(gameRepository.findLeagueIdById(5L)).thenReturn(Optional.of(10L));
        when(communityRepository.lockArchivedForShare(10L)).thenReturn(Optional.of(false));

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
        when(communityRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> gate.requireNotArchived(OwnerType.LEAGUE, OWNER_ID))
                .isInstanceOf(LeagueArchivedException.class)
                .hasMessage("League 100 is archived");
    }

    @Test
    void archivedGroup_throwsGroupArchived() {
        when(communityRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.of(true));

        assertThatThrownBy(() -> gate.requireNotArchived(OwnerType.GROUP, OWNER_ID))
                .isInstanceOf(GroupArchivedException.class)
                .hasMessage("Group 100 is archived");
    }

    @Test
    void toJoin_takesTheStrongLock_beforeItReadsWhetherTheOwnerIsArchived() {
        when(communityRepository.findArchivedIds(Set.of(OWNER_ID))).thenReturn(Set.of(OWNER_ID));

        assertThatThrownBy(() -> gate.requireNotArchivedToJoin(OwnerType.LEAGUE, OWNER_ID))
                .isInstanceOf(LeagueArchivedException.class);

        InOrder order = inOrder(communityRepository);
        order.verify(communityRepository).lock(OWNER_ID);
        order.verify(communityRepository).findArchivedIds(Set.of(OWNER_ID));
        verify(communityRepository, never()).lockArchivedForShare(any());
    }

    @Test
    void archivedIds_queriesOnce_emptyInputNoQuery() {
        when(communityRepository.findArchivedIds(Set.of(1L, 2L, 3L))).thenReturn(Set.of(2L));

        assertThat(gate.archivedIds(Set.of(1L, 2L, 3L))).containsExactly(2L);
        assertThat(gate.archivedIds(Set.of())).isEmpty();

        verify(communityRepository).findArchivedIds(Set.of(1L, 2L, 3L));
        verifyNoMoreInteractions(communityRepository);
    }

    @Nested
    class GameParentLookup {

        @Test
        void gameParentLookup_lockArchived_locksLeaguesAndGroupsInOneAscendingIdOrder() {
            when(communityRepository.lockArchivedForShare(2L)).thenReturn(Optional.of(true));
            when(communityRepository.lockArchivedForShare(3L)).thenReturn(Optional.of(false));
            when(communityRepository.lockArchivedForShare(5L)).thenReturn(Optional.of(false));
            when(communityRepository.lockArchivedForShare(7L)).thenReturn(Optional.of(true));

            // Iterates 7, 3 and 5, 2 on every run, so an unsorted loop always locks the higher id first.
            ArchivedParents archived =
                    gate.lockArchived(new LinkedHashSet<>(List.of(7L, 3L)), new LinkedHashSet<>(List.of(5L, 2L)));

            assertThat(archived.leagueIds()).containsExactly(7L);
            assertThat(archived.groupIds()).containsExactly(2L);
            InOrder order = inOrder(communityRepository);
            order.verify(communityRepository).lockArchivedForShare(2L);
            order.verify(communityRepository).lockArchivedForShare(3L);
            order.verify(communityRepository).lockArchivedForShare(5L);
            order.verify(communityRepository).lockArchivedForShare(7L);
        }

        @Test
        void gameParentLookup_archived_readsBothKindsWithoutALock() {
            when(communityRepository.findArchivedIds(Set.of(1L, 2L, 4L, 5L))).thenReturn(Set.of(2L, 5L));

            ArchivedParents archived = gate.archived(Set.of(1L, 2L), Set.of(4L, 5L));

            assertThat(archived.leagueIds()).containsExactly(2L);
            assertThat(archived.groupIds()).containsExactly(5L);
            verify(communityRepository, never()).lockArchivedForShare(any());
        }
    }

    @Test
    void active_orMissing_passes() {
        when(communityRepository.lockArchivedForShare(OWNER_ID)).thenReturn(Optional.of(false));
        when(communityRepository.lockArchivedForShare(200L)).thenReturn(Optional.empty());

        assertThatCode(() -> gate.requireNotArchived(OwnerType.LEAGUE, OWNER_ID))
                .doesNotThrowAnyException();
        assertThatCode(() -> gate.requireNotArchived(OwnerType.GROUP, 200L)).doesNotThrowAnyException();
        verify(communityRepository).lockArchivedForShare(OWNER_ID);
        verify(communityRepository).lockArchivedForShare(200L);
    }
}
