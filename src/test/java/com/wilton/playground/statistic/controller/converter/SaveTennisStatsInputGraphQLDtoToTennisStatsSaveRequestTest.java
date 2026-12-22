package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveTennisStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.TennisStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveTennisStatsInputGraphQLDtoToTennisStatsSaveRequestTest {

    private final SaveTennisStatsInputGraphQLDtoToTennisStatsSaveRequest converter =
            new SaveTennisStatsInputGraphQLDtoToTennisStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveTennisStatsInputGraphQLDto input = new SaveTennisStatsInputGraphQLDto(
                10L,
                5L,
                ArgumentValue.ofNullable(12),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(45),
                ArgumentValue.ofNullable(60),
                ArgumentValue.ofNullable(35),
                ArgumentValue.ofNullable(45),
                ArgumentValue.ofNullable(8),
                ArgumentValue.ofNullable(15),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(9),
                ArgumentValue.ofNullable(5),
                ArgumentValue.ofNullable(7),
                ArgumentValue.ofNullable(25),
                ArgumentValue.ofNullable(55),
                ArgumentValue.ofNullable(30),
                ArgumentValue.ofNullable(18),
                ArgumentValue.ofNullable(68));

        TennisStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getUserId());
        assertEquals(5L, result.getGameId());
        assertEquals(12, result.getAces().value());
        assertEquals(3, result.getDoubleFaults().value());
        assertEquals(45, result.getFirstServesIn().value());
        assertEquals(60, result.getFirstServeAttempts().value());
        assertEquals(35, result.getFirstServePointsWon().value());
        assertEquals(45, result.getFirstServePointsPlayed().value());
        assertEquals(8, result.getSecondServePointsWon().value());
        assertEquals(15, result.getSecondServePointsPlayed().value());
        assertEquals(4, result.getBreakPointsConverted().value());
        assertEquals(9, result.getBreakPointOpportunities().value());
        assertEquals(5, result.getBreakPointsSaved().value());
        assertEquals(7, result.getBreakPointsFaced().value());
        assertEquals(25, result.getReturnPointsWon().value());
        assertEquals(55, result.getReturnPointsPlayed().value());
        assertEquals(30, result.getWinners().value());
        assertEquals(18, result.getUnforcedErrors().value());
        assertEquals(68, result.getTotalPointsWon().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveTennisStatsInputGraphQLDto input = new SaveTennisStatsInputGraphQLDto(
                10L,
                5L,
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
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        TennisStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getUserId());
        assertEquals(5L, result.getGameId());
        assertTrue(result.getAces().isOmitted());
        assertTrue(result.getDoubleFaults().isOmitted());
        assertTrue(result.getFirstServesIn().isOmitted());
        assertTrue(result.getFirstServeAttempts().isOmitted());
        assertTrue(result.getFirstServePointsWon().isOmitted());
        assertTrue(result.getFirstServePointsPlayed().isOmitted());
        assertTrue(result.getSecondServePointsWon().isOmitted());
        assertTrue(result.getSecondServePointsPlayed().isOmitted());
        assertTrue(result.getBreakPointsConverted().isOmitted());
        assertTrue(result.getBreakPointOpportunities().isOmitted());
        assertTrue(result.getBreakPointsSaved().isOmitted());
        assertTrue(result.getBreakPointsFaced().isOmitted());
        assertTrue(result.getReturnPointsWon().isOmitted());
        assertTrue(result.getReturnPointsPlayed().isOmitted());
        assertTrue(result.getWinners().isOmitted());
        assertTrue(result.getUnforcedErrors().isOmitted());
        assertTrue(result.getTotalPointsWon().isOmitted());
    }
}
