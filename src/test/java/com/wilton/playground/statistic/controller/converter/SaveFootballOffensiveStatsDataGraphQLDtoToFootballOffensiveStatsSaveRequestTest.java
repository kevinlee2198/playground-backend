package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveFootballOffensiveStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballOffensiveStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveFootballOffensiveStatsDataGraphQLDtoToFootballOffensiveStatsSaveRequestTest {

    private final SaveFootballOffensiveStatsDataGraphQLDtoToFootballOffensiveStatsSaveRequest converter =
            new SaveFootballOffensiveStatsDataGraphQLDtoToFootballOffensiveStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveFootballOffensiveStatsDataGraphQLDto input = new SaveFootballOffensiveStatsDataGraphQLDto(
                10L,
                ArgumentValue.ofNullable(22),
                ArgumentValue.ofNullable(35),
                ArgumentValue.ofNullable(280),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(14),
                ArgumentValue.ofNullable(8),
                ArgumentValue.ofNullable(45),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(6),
                ArgumentValue.ofNullable(9),
                ArgumentValue.ofNullable(72),
                ArgumentValue.ofNullable(1));

        FootballOffensiveStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        // gameId is not set by data converter (bulk use-case sets it separately)
        assertNull(result.getGameId());
        assertEquals(22, result.getCompletions().value());
        assertEquals(35, result.getPassAttempts().value());
        assertEquals(280, result.getPassingYards().value());
        assertEquals(3, result.getPassingTouchdowns().value());
        assertEquals(1, result.getInterceptionsThrown().value());
        assertEquals(2, result.getSacksTaken().value());
        assertEquals(14, result.getSackYardsLost().value());
        assertEquals(8, result.getRushAttempts().value());
        assertEquals(45, result.getRushingYards().value());
        assertEquals(1, result.getRushingTouchdowns().value());
        assertEquals(1, result.getFumbles().value());
        assertEquals(0, result.getFumblesLost().value());
        assertEquals(6, result.getReceptions().value());
        assertEquals(9, result.getTargets().value());
        assertEquals(72, result.getReceivingYards().value());
        assertEquals(1, result.getReceivingTouchdowns().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveFootballOffensiveStatsDataGraphQLDto input = new SaveFootballOffensiveStatsDataGraphQLDto(
                10L,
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
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        FootballOffensiveStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertTrue(result.getCompletions().isOmitted());
        assertTrue(result.getPassAttempts().isOmitted());
        assertTrue(result.getPassingYards().isOmitted());
        assertTrue(result.getPassingTouchdowns().isOmitted());
        assertTrue(result.getInterceptionsThrown().isOmitted());
        assertTrue(result.getSacksTaken().isOmitted());
        assertTrue(result.getSackYardsLost().isOmitted());
        assertTrue(result.getRushAttempts().isOmitted());
        assertTrue(result.getRushingYards().isOmitted());
        assertTrue(result.getRushingTouchdowns().isOmitted());
        assertTrue(result.getFumbles().isOmitted());
        assertTrue(result.getFumblesLost().isOmitted());
        assertTrue(result.getReceptions().isOmitted());
        assertTrue(result.getTargets().isOmitted());
        assertTrue(result.getReceivingYards().isOmitted());
        assertTrue(result.getReceivingTouchdowns().isOmitted());
    }
}
