package com.wilton.playground.statistic.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.wilton.playground.statistic.controller.dto.BaseballFieldingStatsGraphQLDto;
import com.wilton.playground.statistic.domain.baseball.BaseballFieldingStats;
import org.junit.jupiter.api.Test;

class BaseballFieldingStatsToBaseballFieldingStatsGraphQLDtoTest {

    private final BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto converter =
            new BaseballFieldingStatsToBaseballFieldingStatsGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        BaseballFieldingStats entity = new BaseballFieldingStats();
        entity.setId(77L);

        entity.setAthlete(TestAthletes.athlete(15L, 3L));

        entity.setPutouts(8);
        entity.setAssists(3);
        entity.setErrors(1);
        entity.recalculate();

        BaseballFieldingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(77L, result.getId());
        assertEquals(15L, result.getAthlete().accountId());
        assertEquals(3L, result.getGameId());
        assertEquals(8, result.getPutouts());
        assertEquals(3, result.getAssists());
        assertEquals(1, result.getErrors());
        assertEquals(0.917f, result.getFieldingPercentage(), 0.0005f);
    }

    @Test
    void convert_nullStatFields_mapsNullValues() {
        BaseballFieldingStats entity = new BaseballFieldingStats();
        entity.setId(1L);

        entity.setAthlete(TestAthletes.athlete(1L, 1L));

        BaseballFieldingStatsGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertNull(result.getPutouts());
        assertNull(result.getAssists());
        assertNull(result.getErrors());
        assertNull(result.getFieldingPercentage());
    }
}
