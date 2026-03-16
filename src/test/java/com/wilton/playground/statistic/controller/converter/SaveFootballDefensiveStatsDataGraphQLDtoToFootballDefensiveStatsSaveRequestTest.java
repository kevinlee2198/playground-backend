package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveFootballDefensiveStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballDefensiveStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveFootballDefensiveStatsDataGraphQLDtoToFootballDefensiveStatsSaveRequestTest {

    private final SaveFootballDefensiveStatsDataGraphQLDtoToFootballDefensiveStatsSaveRequest converter =
            new SaveFootballDefensiveStatsDataGraphQLDtoToFootballDefensiveStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveFootballDefensiveStatsDataGraphQLDto input = new SaveFootballDefensiveStatsDataGraphQLDto(
                20L,
                ArgumentValue.ofNullable(6),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(18),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(5),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(1));

        FootballDefensiveStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(20L, result.getPlayerId());
        // gameId is not set by data converter (bulk use-case sets it separately)
        assertNull(result.getGameId());
        assertEquals(6, result.getSoloTackles().value());
        assertEquals(3, result.getAssistedTackles().value());
        assertEquals(2, result.getSacks().value());
        assertEquals(4, result.getTacklesForLoss().value());
        assertEquals(2, result.getPassesDefended().value());
        assertEquals(1, result.getInterceptions().value());
        assertEquals(18, result.getInterceptionReturnYards().value());
        assertEquals(0, result.getInterceptionReturnTouchdowns().value());
        assertEquals(1, result.getForcedFumbles().value());
        assertEquals(1, result.getFumbleRecoveries().value());
        assertEquals(5, result.getFumbleReturnYards().value());
        assertEquals(0, result.getFumbleReturnTouchdowns().value());
        assertEquals(1, result.getSafeties().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveFootballDefensiveStatsDataGraphQLDto input = new SaveFootballDefensiveStatsDataGraphQLDto(
                20L,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        FootballDefensiveStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(20L, result.getPlayerId());
        assertTrue(result.getSoloTackles().isOmitted());
        assertTrue(result.getAssistedTackles().isOmitted());
        assertTrue(result.getSacks().isOmitted());
        assertTrue(result.getTacklesForLoss().isOmitted());
        assertTrue(result.getPassesDefended().isOmitted());
        assertTrue(result.getInterceptions().isOmitted());
        assertTrue(result.getInterceptionReturnYards().isOmitted());
        assertTrue(result.getInterceptionReturnTouchdowns().isOmitted());
        assertTrue(result.getForcedFumbles().isOmitted());
        assertTrue(result.getFumbleRecoveries().isOmitted());
        assertTrue(result.getFumbleReturnYards().isOmitted());
        assertTrue(result.getFumbleReturnTouchdowns().isOmitted());
        assertTrue(result.getSafeties().isOmitted());
    }
}
