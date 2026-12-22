package com.wilton.playground.league.competition.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LeagueTeamRosterUsersTest {

    private static final Long TEAM_ID = 50L;

    @Mock
    private LeagueTeamRosterRepository rosterRepository;

    @Mock
    private LeaguePlayerRepository playerRepository;

    private LeagueTeamRosterUsers rosterUsers;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        rosterUsers = new LeagueTeamRosterUsers(rosterRepository, playerRepository);
    }

    @Test
    void realUserIdsForTeam_returnsUserIdsOfActiveRosterPlayers_skippingPlaceholders() {
        when(rosterRepository.findByTeamIdAndRemovedAtIsNull(TEAM_ID)).thenReturn(List.of(roster(1L), roster(2L)));
        when(playerRepository.findByIdIn(List.of(1L, 2L))).thenReturn(List.of(player(1L, 70L), player(2L, null)));

        assertThat(rosterUsers.realUserIdsForTeam(TEAM_ID)).containsExactly(70L);
    }

    private static LeagueTeamRoster roster(Long playerId) {
        LeagueTeamRoster roster = new LeagueTeamRoster();
        roster.setTeamId(TEAM_ID);
        roster.setPlayerId(playerId);
        return roster;
    }

    private static LeaguePlayer player(Long id, Long userId) {
        LeaguePlayer player = new LeaguePlayer();
        player.setId(id);
        player.setUserId(userId);
        return player;
    }
}
