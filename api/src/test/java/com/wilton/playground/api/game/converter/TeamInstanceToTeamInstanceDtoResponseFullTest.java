package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.domain.Team;
import com.wilton.playground.game.domain.TeamInstance;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class TeamInstanceToTeamInstanceDtoResponseFullTest {
    TeamInstanceToTeamInstanceDtoResponseFull converter = new TeamInstanceToTeamInstanceDtoResponseFull();

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new TeamInstance()));
    }

    @Test
    public void testConvert() {
        Player player = new Player();
        player.setId(3L);
        player.setFirstName("Kevin");

        Team team = new Team();
        team.setId(5L);

        TeamInstance model = new TeamInstance();
        model.setId(1L);
        model.setName("some team instance");
        model.setDescription(" some description");
        model.addPlayer(player);
        model.setTeam(team);

        TeamInstanceDto.Response.Public response = converter.convert(model);
        assertNotNull(response);
        assertEquals(model.getId(), response.id());
        assertEquals(model.getName(), response.name());
        assertEquals(model.getDescription(), response.description());
        assertEquals(model.getPlayers().size(), response.players().size());
        assertEquals(model.getTeam().getId(), response.teamId());
    }
}
