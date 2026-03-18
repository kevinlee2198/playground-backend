package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveBaseballBattingStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballBattingStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequestTest {

    private final SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest converter =
            new SaveBaseballBattingStatsDataGraphQLDtoToBaseballBattingStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        SaveBaseballBattingStatsDataGraphQLDto input = new SaveBaseballBattingStatsDataGraphQLDto(
                10L,
                ArgumentValue.ofNullable(4),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(3),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(0));

        BaseballBattingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        // gameId is not set by data converter (bulk use-case sets it separately)
        assertNull(result.getGameId());
        assertEquals(4, result.getAtBats().value());
        assertEquals(1, result.getRuns().value());
        assertEquals(2, result.getHits().value());
        assertEquals(1, result.getDoubles().value());
        assertEquals(0, result.getTriples().value());
        assertEquals(1, result.getHomeRuns().value());
        assertEquals(3, result.getRbi().value());
        assertEquals(2, result.getWalks().value());
        assertEquals(1, result.getStrikeouts().value());
        assertEquals(1, result.getStolenBases().value());
        assertEquals(0, result.getCaughtStealing().value());
        assertEquals(0, result.getHitByPitch().value());
        assertEquals(0, result.getSacrifices().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveBaseballBattingStatsDataGraphQLDto input = new SaveBaseballBattingStatsDataGraphQLDto(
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
                ArgumentValue.omitted());

        BaseballBattingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(10L, result.getPlayerId());
        assertTrue(result.getAtBats().isOmitted());
        assertTrue(result.getRuns().isOmitted());
        assertTrue(result.getHits().isOmitted());
        assertTrue(result.getDoubles().isOmitted());
        assertTrue(result.getTriples().isOmitted());
        assertTrue(result.getHomeRuns().isOmitted());
        assertTrue(result.getRbi().isOmitted());
        assertTrue(result.getWalks().isOmitted());
        assertTrue(result.getStrikeouts().isOmitted());
        assertTrue(result.getStolenBases().isOmitted());
        assertTrue(result.getCaughtStealing().isOmitted());
        assertTrue(result.getHitByPitch().isOmitted());
        assertTrue(result.getSacrifices().isOmitted());
    }
}
