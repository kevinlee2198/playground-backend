package com.wilton.playground.game.service.impl;

import com.wilton.playground.game.domain.TeamInstance;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamInstanceRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.TeamInstanceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

public class TeamInstanceServiceImplTest {
    private AutoCloseable closeable;
    private TeamInstanceService teamInstanceService;
    @Mock
    private TeamInstanceRepository teamInstanceRepository;
    @Mock
    private PlayerRepository playerRepository;
    @Mock
    private TeamRepository teamRepository;

    @BeforeEach
    public void setUp() {
        closeable = MockitoAnnotations.openMocks(this);
        teamInstanceService = new TeamInstanceServiceImpl(teamInstanceRepository, playerRepository, teamRepository);
    }

    @AfterEach
    void closeService() throws Exception {
        closeable.close();
    }

    @Test
    public void testGetTeamInstances_empty() {
        when(teamInstanceRepository.findAllById(any())).thenReturn(Collections.emptyList());
        List<TeamInstance> result = teamInstanceService.getTeamInstances(Set.of(1L, 2L, 3L));
        assertNotNull(result);
        assertEquals(0, result.size());
    }
}
