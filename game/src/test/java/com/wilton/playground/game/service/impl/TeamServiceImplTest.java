package com.wilton.playground.game.service.impl;

import com.wilton.playground.game.domain.Team;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.TeamService;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TeamServiceImplTest {
    private AutoCloseable closeable;
    private TeamService teamService;
    @Mock
    private TeamRepository teamRepository;
    @Mock
    private PlayerRepository playerRepository;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        teamService = new TeamServiceImpl(teamRepository, playerRepository);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetTeamById() {
        Team team = new Team();
        team.setId(1L);
        Optional<Team> teamOptional = Optional.of(team);
        when(teamRepository.findById(anyLong())).thenReturn(teamOptional);

        Optional<Team> returnedTeam = teamService.getTeam(1L);
        assertTrue(returnedTeam.isPresent());
        verify(teamRepository).findById(1L);
        verify(teamRepository, never()).findAll();
    }

    @Test
    public void testGetTeamsByIds() {
        Team team1 = new Team();
        team1.setId(1L);
        Team team2 = new Team();
        team2.setId(2L);

        when(teamRepository.findAllById(any())).thenReturn(List.of(team1, team2));

        List<Team> teams = teamService.getTeams(Set.of(1L, 2L));
        assertNotNull(teams);
        assertEquals(2L, teams.size());
    }

    @Test
    public void testSaveTeam() {
        TeamSaveRequest teamSaveRequest = new TeamSaveRequest(
                null, "Test Team", "Team Description", Collections.emptySet()
        );

        Team expected = new Team();
        expected.setId(5L);
        expected.setName(teamSaveRequest.getName());
        expected.setDescription(teamSaveRequest.getDescription());
        when(teamRepository.save(any(Team.class))).thenReturn(expected);

        Team savedTeam = teamService.saveTeam(teamSaveRequest);

        assertEquals(expected.getId(), savedTeam.getId());
        assertEquals(expected.getName(), savedTeam.getName());
        assertEquals(expected.getDescription(), savedTeam.getDescription());
    }

    @Test
    public void testDeleteTeam() {
        final Long idToDelete = 2L;
        teamService.deleteTeam(idToDelete);
        verify(teamRepository).deleteById(idToDelete);
    }
}
