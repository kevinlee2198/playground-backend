package com.wilton.playground.api.game.converter;

import com.wilton.playground.api.game.controller.dto.GameDto;
import com.wilton.playground.api.game.controller.dto.TeamInstanceDto;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.game.service.dto.GameSaveRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class GameDtoRequestSaveToGameSaveRequestTest {
    private final GameDtoRequestSaveToGameSaveRequest converter = new GameDtoRequestSaveToGameSaveRequest();

    @Test
    public void testEmptyObject() {
        assertNotNull(converter.convert(new GameDto.Request.Save(Instant.now(), null, SportType.BASKETBALL, null)));
    }

    @Test
    public void testConvert() {
        TeamInstanceDto.Request.Save teamInstanceRequest = new TeamInstanceDto.Request.Save(10L,
                "home team",
                "home team description",
                Set.of(1L, 2L, 3L),
                6L,
                Collections.emptyMap());
        GameDto.Request.Save request = new GameDto.Request.Save(
                Instant.now(), null, SportType.BASKETBALL, Set.of(teamInstanceRequest));
        GameSaveRequest result = converter.convert(request);

        assertNotNull(result);
        assertEquals(request.startDate(), result.getStartDate());
        assertEquals(request.endDate(), result.getEndDate());
        assertEquals(request.sportType(), result.getSportType());
        assertEquals(request.teamInstances().size(), result.getTeamInstanceSaveRequests().size());
    }
}