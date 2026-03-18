package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequestTest {

    private final SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequest converter =
            new SaveBaseballFieldingStatsInputGraphQLDtoToBaseballFieldingStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveBaseballFieldingStatsInputGraphQLDto input = new SaveBaseballFieldingStatsInputGraphQLDto(
                15L, 3L, ArgumentValue.ofNullable(8), ArgumentValue.ofNullable(3), ArgumentValue.ofNullable(1));

        BaseballFieldingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(15L, result.getPlayerId());
        assertEquals(3L, result.getGameId());
        assertEquals(8, result.getPutouts().value());
        assertEquals(3, result.getAssists().value());
        assertEquals(1, result.getErrors().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveBaseballFieldingStatsInputGraphQLDto input = new SaveBaseballFieldingStatsInputGraphQLDto(
                15L, 3L, ArgumentValue.omitted(), ArgumentValue.omitted(), ArgumentValue.omitted());

        BaseballFieldingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(15L, result.getPlayerId());
        assertEquals(3L, result.getGameId());
        assertTrue(result.getPutouts().isOmitted());
        assertTrue(result.getAssists().isOmitted());
        assertTrue(result.getErrors().isOmitted());
    }
}
