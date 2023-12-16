package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.domain.game.Team;
import com.wilton.playground.game.service.TeamService;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class TeamApiServiceImplTest {
    private AutoCloseable closeable;
    private TeamApiServiceImpl teamApiService;
    @Mock
    private TeamService teamService;
    @Mock
    private ConversionService conversionService;
    private Jwt principal;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        teamApiService = new TeamApiServiceImpl(teamService, conversionService);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetTeamById() {
        Team team = new Team();
        team.setId(1L);
        team.setName("some name");
        team.setDescription("");
        team.setPlayers(Collections.emptySet());
        when(teamService.getTeam(anyLong())).thenReturn(Optional.of(team));

        TeamDto.Response.Full expected = new TeamDto.Response.Full(
                1L,
                "some name",
                "",
                Collections.emptySet()
        );
        when(conversionService.convert(team, TeamDto.Response.Full.class)).thenReturn(expected);

        TeamDto.Response.Full returnedTeam = teamApiService.getTeam(1L);
        assertNotNull(returnedTeam);
    }

    @Test
    public void testCreateNewTeam() {
        TeamDto.Request.Save request = new TeamDto.Request.Save(
                "Test Team",
                "Some Description",
                Collections.emptySet()
        );

        TeamSaveRequest teamSaveRequest = new TeamSaveRequest();
        teamSaveRequest.setName(request.name());
        teamSaveRequest.setDescription(request.description());

        Team savedTeam = new Team();
        savedTeam.setId(5L);
        savedTeam.setName(request.name());
        savedTeam.setDescription(request.description());

        TeamDto.Response.Full expected = new TeamDto.Response.Full(
                5L,
                request.name(),
                request.description(),
                Collections.emptySet()
        );

        when(teamService.saveTeam(any(), any(TeamSaveRequest.class))).thenReturn(savedTeam);
        when(conversionService.convert(request, TeamSaveRequest.class)).thenReturn(teamSaveRequest);
        when(conversionService.convert(savedTeam, TeamDto.Response.Full.class)).thenReturn(expected);

        TeamDto.Response.Full savedDto = teamApiService.createNewTeam(principal, request);

        assertEquals(expected.id(), savedDto.id());
        assertEquals(expected.name(), savedDto.name());
        assertEquals(expected.description(), savedDto.description());
    }

    @Test
    public void testSaveTeam() {
        TeamDto.Request.Save request = new TeamDto.Request.Save(
                "Test Team",
                "Some Description",
                Collections.emptySet()
        );

        TeamSaveRequest teamSaveRequest = new TeamSaveRequest();
        teamSaveRequest.setName(request.name());
        teamSaveRequest.setDescription(request.description());

        Team savedTeam = new Team();
        savedTeam.setId(5L);
        savedTeam.setName(request.name());
        savedTeam.setDescription(request.description());


        TeamDto.Response.Full expected = new TeamDto.Response.Full(
                5L,
                request.name(),
                request.description(),
                Collections.emptySet()
        );

        when(teamService.saveTeam(any(), any(TeamSaveRequest.class))).thenReturn(savedTeam);
        when(conversionService.convert(request, TeamSaveRequest.class)).thenReturn(teamSaveRequest);
        when(conversionService.convert(savedTeam, TeamDto.Response.Full.class)).thenReturn(expected);

        TeamDto.Response.Full savedDto = teamApiService.createNewTeam(principal, request);

        assertEquals(expected.id(), savedDto.id());
        assertEquals(expected.name(), savedDto.name());
        assertEquals(expected.description(), savedDto.description());
    }

    @Test
    public void testDeleteTeam() {
        final Long idToDelete = 2L;
        teamApiService.deleteTeam(principal, idToDelete);
        verify(teamService).deleteTeam(any(), eq(idToDelete));
    }
}
