package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveBaseballFieldingStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballFieldingStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequestTest {

    private final SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequest converter =
            new SaveBaseballFieldingStatsDataGraphQLDtoToBaseballFieldingStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveBaseballFieldingStatsDataGraphQLDto input = new SaveBaseballFieldingStatsDataGraphQLDto(
                15L, ArgumentValue.ofNullable(8), ArgumentValue.ofNullable(3), ArgumentValue.ofNullable(1));

        BaseballFieldingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(15L, result.getPlayerId());
        // gameId is not set by data converter (bulk use-case sets it separately)
        assertNull(result.getGameId());
        assertEquals(8, result.getPutouts().value());
        assertEquals(3, result.getAssists().value());
        assertEquals(1, result.getErrors().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveBaseballFieldingStatsDataGraphQLDto input = new SaveBaseballFieldingStatsDataGraphQLDto(
                15L, ArgumentValue.omitted(), ArgumentValue.omitted(), ArgumentValue.omitted());

        BaseballFieldingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(15L, result.getPlayerId());
        assertTrue(result.getPutouts().isOmitted());
        assertTrue(result.getAssists().isOmitted());
        assertTrue(result.getErrors().isOmitted());
    }
}
