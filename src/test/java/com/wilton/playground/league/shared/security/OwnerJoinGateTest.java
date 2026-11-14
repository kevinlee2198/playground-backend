package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.GroupArchivedException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class OwnerJoinGateTest {

    private static final Long OWNER_ID = 100L;

    @Mock
    private LeagueRepository leagueRepository;

    @Mock
    private GroupRepository groupRepository;

    private OwnerJoinGate gate;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        gate = new OwnerJoinGate(leagueRepository, groupRepository);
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
