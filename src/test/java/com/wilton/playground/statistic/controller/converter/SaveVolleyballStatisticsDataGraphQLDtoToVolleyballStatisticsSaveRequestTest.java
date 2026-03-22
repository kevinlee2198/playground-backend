package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveVolleyballStatisticsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.VolleyballStatisticsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequestTest {

    private final SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest converter =
            new SaveVolleyballStatisticsDataGraphQLDtoToVolleyballStatisticsSaveRequest();

    @Test
    void convert_mapsPlayerIdAndStatFields() {
        SaveVolleyballStatisticsDataGraphQLDto input = new SaveVolleyballStatisticsDataGraphQLDto(
                10L,
                ArgumentValue.ofNullable(8),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(15),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(6),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(12),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(30));

        VolleyballStatisticsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertNull(result.getGameId());
        assertEquals(8, result.getKills().value());
        assertEquals(2, result.getAttackErrors().value());
        assertEquals(15, result.getAttackAttempts().value());
        assertEquals(3, result.getAces().value());
        assertEquals(1, result.getServiceErrors().value());
        assertEquals(6, result.getBlocks().value());
        assertEquals(0, result.getBlockErrors().value());
        assertEquals(12, result.getDigs().value());
        assertEquals(2, result.getReceptionErrors().value());
        assertEquals(30, result.getAssists().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveVolleyballStatisticsDataGraphQLDto input = new SaveVolleyballStatisticsDataGraphQLDto(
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
                ArgumentValue.omitted());

        VolleyballStatisticsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertNull(result.getGameId());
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
