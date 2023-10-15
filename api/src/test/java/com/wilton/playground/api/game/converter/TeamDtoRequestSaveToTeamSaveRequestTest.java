package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamDto;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class TeamDtoRequestSaveToTeamSaveRequestTest {
    private TeamDtoRequestSaveToTeamSaveRequest converter;

    @BeforeEach
    public void setUp() {
        converter = new TeamDtoRequestSaveToTeamSaveRequest();
    }

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new TeamDto.Request.Save(
                "My Team",
                "",
                Collections.emptySet()
        )));
    }

    @Test
    public void testConvert() {
        Set<Long> playerIds = Set.of(2L, 4L, 5L);
        TeamDto.Request.Save request = new TeamDto.Request.Save(
                "My Team",
                "My Description",
                playerIds
        );

        TeamSaveRequest team = converter.convert(request);

        assertNotNull(team);
        assertEquals(request.name(), team.getName());
        assertEquals(request.description(), team.getDescription());
        for (Long playerIs : team.getPlayerIds()) {
            assert (playerIds.contains(playerIs));
        }
    }
}
