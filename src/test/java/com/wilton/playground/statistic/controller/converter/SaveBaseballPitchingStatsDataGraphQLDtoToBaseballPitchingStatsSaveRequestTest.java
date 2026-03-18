package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.statistic.controller.dto.SaveBaseballPitchingStatsDataGraphQLDto;
import com.wilton.playground.statistic.service.dto.BaseballPitchingStatsSaveRequest;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequestTest {

    private final SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequest converter =
            new SaveBaseballPitchingStatsDataGraphQLDtoToBaseballPitchingStatsSaveRequest();

    @Test
    void convert_mapsAllFieldsCorrectly_withInningsPitchedConversion() {
        // 6.2f in baseball notation = 6 whole innings + 2 thirds = 20 thirds
        SaveBaseballPitchingStatsDataGraphQLDto input = new SaveBaseballPitchingStatsDataGraphQLDto(
                20L,
                ArgumentValue.ofNullable(6.2f),
                ArgumentValue.ofNullable(5),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(2),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(8),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(1),
                ArgumentValue.ofNullable(0),
                ArgumentValue.ofNullable(95),
                ArgumentValue.ofNullable(true),
                ArgumentValue.ofNullable(false),
                ArgumentValue.ofNullable(false));

        BaseballPitchingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(20L, result.getPlayerId());
        // gameId is not set by data converter (bulk use-case sets it separately)
        assertNull(result.getGameId());
        // 6.2f → 20 thirds
        assertEquals(20, result.getInningsPitchedThirds().value());
        assertEquals(5, result.getHitsAllowed().value());
        assertEquals(2, result.getRunsAllowed().value());
        assertEquals(2, result.getEarnedRuns().value());
        assertEquals(1, result.getWalks().value());
        assertEquals(8, result.getStrikeouts().value());
        assertEquals(0, result.getHomeRunsAllowed().value());
        assertEquals(1, result.getHitBatsmen().value());
        assertEquals(0, result.getWildPitches().value());
        assertEquals(95, result.getPitchCount().value());
        assertEquals(true, result.getWin().value());
        assertEquals(false, result.getLoss().value());
        assertEquals(false, result.getCreditedSave().value());
    }

    @Test
    void convert_inningsPitched_6_1_maps_to_19_thirds() {
        // 6.1f in baseball notation = 6 whole innings + 1 third = 19 thirds
        SaveBaseballPitchingStatsDataGraphQLDto input = new SaveBaseballPitchingStatsDataGraphQLDto(
                20L,
                ArgumentValue.ofNullable(6.1f),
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

        BaseballPitchingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(19, result.getInningsPitchedThirds().value());
    }

    @Test
    void convert_inningsPitched_explicitNull_isPresent_withNullValue() {
        SaveBaseballPitchingStatsDataGraphQLDto input = new SaveBaseballPitchingStatsDataGraphQLDto(
                20L,
                ArgumentValue.ofNullable(null),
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

        BaseballPitchingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertFalse(result.getInningsPitchedThirds().isOmitted());
        assertNull(result.getInningsPitchedThirds().value());
    }

    @Test
    void convert_omittedStats_remainOmitted() {
        SaveBaseballPitchingStatsDataGraphQLDto input = new SaveBaseballPitchingStatsDataGraphQLDto(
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

        BaseballPitchingStatsSaveRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(20L, result.getPlayerId());
        assertTrue(result.getInningsPitchedThirds().isOmitted());
        assertTrue(result.getHitsAllowed().isOmitted());
        assertTrue(result.getRunsAllowed().isOmitted());
        assertTrue(result.getEarnedRuns().isOmitted());
        assertTrue(result.getWalks().isOmitted());
        assertTrue(result.getStrikeouts().isOmitted());
        assertTrue(result.getHomeRunsAllowed().isOmitted());
        assertTrue(result.getHitBatsmen().isOmitted());
        assertTrue(result.getWildPitches().isOmitted());
        assertTrue(result.getPitchCount().isOmitted());
        assertTrue(result.getWin().isOmitted());
        assertTrue(result.getLoss().isOmitted());
        assertTrue(result.getCreditedSave().isOmitted());
    }
}
