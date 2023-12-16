package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.domain.game.Team;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class TeamToTeamDtoResponseFullTest {
    private TeamToTeamDtoResponseFull converter;

    @BeforeEach
    public void setUp() {
        converter = new TeamToTeamDtoResponseFull();
    }

    @Test
    public void testEmptyObject() {
        Team team = new Team();
        team.addPlayers(Collections.emptySet());
        assertNotNull(converter.convert(team));
    }

    @Test
    public void testConvert() {
        Team team = new Team();
        team.setId(1L);
        team.setName("My Team");
        team.setDescription("My Description");
        team.addPlayers(Collections.emptySet());

        TeamDto.Response.Full response = converter.convert(team);

        assertNotNull(response);
        assertEquals(team.getId(), response.id());
        assertEquals(team.getName(), response.name());
        assertEquals(team.getDescription(), response.description());
    }
}
