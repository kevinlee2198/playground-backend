package com.wilton.playground.game.converter;

import com.wilton.playground.domain.game.Team;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class TeamSaveRequestToTeamTest {
    @Test
    public void testConvert() {
        TeamSaveRequest saveRequest = new TeamSaveRequest(5L, "name", "description", Set.of(1L, 2L, 3L));

        Team expected = new Team();
        expected.setId(5L);
        expected.setName("name");
        expected.setDescription("description");

        Team result = new TeamSaveRequestToTeam().convert(saveRequest);

        assertEquals(expected.getId(), result.getId());
        assertEquals(expected.getName()  , result.getName());
        assertEquals(expected.getDescription(), result.getDescription());
    }
}
