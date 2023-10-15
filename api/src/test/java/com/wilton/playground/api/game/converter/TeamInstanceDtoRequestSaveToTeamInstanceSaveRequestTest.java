package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class TeamInstanceDtoRequestSaveToTeamInstanceSaveRequestTest {
    private final TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest converter = new TeamInstanceDtoRequestSaveToTeamInstanceSaveRequest();

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new TeamInstanceDto.Request.Save(10L, "", "", null, null, null)));
    }

    @Test
    public void testConvert() {
        TeamInstanceDto.Request.Save request = new TeamInstanceDto.Request.Save(10L,
                "home team",
                "home team description",
                Set.of(1L, 2L, 3L),
                6L,
                Collections.emptyMap());
        TeamInstanceSaveRequest saveRequest = converter.convert(request);

        assertNotNull(saveRequest);
        assertEquals(request.id(), saveRequest.getId());
        assertEquals(request.name(), saveRequest.getName());
        assertEquals(request.description(), saveRequest.getDescription());
        assertEquals(request.playerIds(), saveRequest.getPlayerIds());
        assertEquals(request.teamId(), saveRequest.getTeamId());
    }
}
