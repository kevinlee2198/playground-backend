package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsInputGraphQLDto;
import com.wilton.playground.statistic.service.dto.VolleyballStatisticsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequestTest {

    private final SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest converter =
            new SaveVolleyballStatisticsInputGraphQLDtoToVolleyballStatisticsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveVolleyballStatisticsInputGraphQLDto input = new SaveVolleyballStatisticsInputGraphQLDto(
                10L,
                5L,
                ArgumentValue.ofNullable(12),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(20),
                ArgumentValue.ofNullable(5),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(18),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(25));

        VolleyballStatisticsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertEquals(5L, result.getGameId());
        assertEquals(12, result.getKills().value());
        assertEquals(3, result.getAttackErrors().value());
        assertEquals(20, result.getAttackAttempts().value());
        assertEquals(5, result.getAces().value());
        assertEquals(2, result.getServiceErrors().value());
        assertEquals(4, result.getBlocks().value());
        assertEquals(1, result.getBlockErrors().value());
        assertEquals(18, result.getDigs().value());
        assertEquals(3, result.getReceptionErrors().value());
        assertEquals(25, result.getAssists().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveVolleyballStatisticsInputGraphQLDto input = new SaveVolleyballStatisticsInputGraphQLDto(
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
                ArgumentValue.omitted());

        VolleyballStatisticsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertEquals(5L, result.getGameId());
        assertTrue(result.getKills().isOmitted());
        assertTrue(result.getAttackErrors().isOmitted());
        assertTrue(result.getAttackAttempts().isOmitted());
        assertTrue(result.getAces().isOmitted());
        assertTrue(result.getServiceErrors().isOmitted());
        assertTrue(result.getBlocks().isOmitted());
        assertTrue(result.getBlockErrors().isOmitted());
        assertTrue(result.getDigs().isOmitted());
        assertTrue(result.getReceptionErrors().isOmitted());
        assertTrue(result.getAssists().isOmitted());
    }
}
