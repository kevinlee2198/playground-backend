package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveFootballSpecialTeamsStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.FootballSpecialTeamsStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveFootballSpecialTeamsStatsDataGraphQLDtoToFootballSpecialTeamsStatsSaveRequestTest {

    private final SaveFootballSpecialTeamsStatsDataGraphQLDtoToFootballSpecialTeamsStatsSaveRequest converter =
            new SaveFootballSpecialTeamsStatsDataGraphQLDtoToFootballSpecialTeamsStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveFootballSpecialTeamsStatsDataGraphQLDto input = new SaveFootballSpecialTeamsStatsDataGraphQLDto(
                30L,
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(52),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(5),
                ArgumentValue.ofNullable(220),
                ArgumentValue.ofNullable(48),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(18),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(67),
                ArgumentValue.ofNullable(1));

        FootballSpecialTeamsStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(30L, result.getPlayerId());
        // gameId is not set by data converter (bulk use-case sets it separately)
        assertNull(result.getGameId());
        assertEquals(3, result.getFieldGoalsMade().value());
        assertEquals(4, result.getFieldGoalsAttempted().value());
        assertEquals(52, result.getLongestFieldGoal().value());
        assertEquals(4, result.getExtraPointsMade().value());
        assertEquals(4, result.getExtraPointsAttempted().value());
        assertEquals(5, result.getPunts().value());
        assertEquals(220, result.getPuntYards().value());
        assertEquals(48, result.getLongestPunt().value());
        assertEquals(2, result.getPuntReturns().value());
        assertEquals(18, result.getPuntReturnYards().value());
        assertEquals(0, result.getPuntReturnTouchdowns().value());
        assertEquals(3, result.getKickReturns().value());
        assertEquals(67, result.getKickReturnYards().value());
        assertEquals(1, result.getKickReturnTouchdowns().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveFootballSpecialTeamsStatsDataGraphQLDto input = new SaveFootballSpecialTeamsStatsDataGraphQLDto(
                30L,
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

        FootballSpecialTeamsStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(30L, result.getPlayerId());
        assertTrue(result.getFieldGoalsMade().isOmitted());
        assertTrue(result.getFieldGoalsAttempted().isOmitted());
        assertTrue(result.getLongestFieldGoal().isOmitted());
        assertTrue(result.getExtraPointsMade().isOmitted());
        assertTrue(result.getExtraPointsAttempted().isOmitted());
        assertTrue(result.getPunts().isOmitted());
        assertTrue(result.getPuntYards().isOmitted());
        assertTrue(result.getLongestPunt().isOmitted());
        assertTrue(result.getPuntReturns().isOmitted());
        assertTrue(result.getPuntReturnYards().isOmitted());
        assertTrue(result.getPuntReturnTouchdowns().isOmitted());
        assertTrue(result.getKickReturns().isOmitted());
        assertTrue(result.getKickReturnYards().isOmitted());
        assertTrue(result.getKickReturnTouchdowns().isOmitted());
    }
}
