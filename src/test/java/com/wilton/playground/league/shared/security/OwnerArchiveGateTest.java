package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class OwnerArchiveGateTest {

    private static final Long OWNER_ID = 100L;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GroupRepository groupRepository;

    private OwnerArchiveGate gate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gate = new OwnerArchiveGate(leagueRepository, groupRepository);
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
