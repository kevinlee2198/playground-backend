package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SavePickleballStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.PickleballStatisticsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SavePickleballStatisticsInputGraphQLDtoToPickleballStatisticsSaveRequestTest {

    private final SavePickleballStatisticsInputGraphQLDtoToPickleballStatisticsSaveRequest converter =
            new SavePickleballStatisticsInputGraphQLDtoToPickleballStatisticsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SavePickleballStatisticsInputGraphQLDto input = new SavePickleballStatisticsInputGraphQLDto(
                10L,
                5L,
                ArgumentValue.ofNullable(8),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(25),
                ArgumentValue.ofNullable(12),
                ArgumentValue.ofNullable(5),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(15),
                ArgumentValue.ofNullable(10),
                ArgumentValue.ofNullable(7),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(9),
                ArgumentValue.ofNullable(2));

        PickleballStatisticsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertEquals(5L, result.getGameId());
        assertEquals(8, result.getAces().value());
        assertEquals(3, result.getFaults().value());
        assertEquals(1, result.getDoubleFaults().value());
        assertEquals(25, result.getPointsWon().value());
        assertEquals(12, result.getWinners().value());
        assertEquals(5, result.getUnforcedErrors().value());
        assertEquals(4, result.getForcedErrors().value());
        assertEquals(15, result.getDinks().value());
        assertEquals(10, result.getDrives().value());
        assertEquals(7, result.getDrops().value());
        assertEquals(3, result.getLobs().value());
        assertEquals(9, result.getVolleys().value());
        assertEquals(2, result.getOverheads().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SavePickleballStatisticsInputGraphQLDto input = new SavePickleballStatisticsInputGraphQLDto(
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
                ArgumentValue.omitted());

        PickleballStatisticsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertEquals(5L, result.getGameId());
        assertTrue(result.getAces().isOmitted());
        assertTrue(result.getFaults().isOmitted());
        assertTrue(result.getDoubleFaults().isOmitted());
        assertTrue(result.getPointsWon().isOmitted());
        assertTrue(result.getWinners().isOmitted());
        assertTrue(result.getUnforcedErrors().isOmitted());
        assertTrue(result.getForcedErrors().isOmitted());
        assertTrue(result.getDinks().isOmitted());
        assertTrue(result.getDrives().isOmitted());
        assertTrue(result.getDrops().isOmitted());
        assertTrue(result.getLobs().isOmitted());
        assertTrue(result.getVolleys().isOmitted());
        assertTrue(result.getOverheads().isOmitted());
    }
}
