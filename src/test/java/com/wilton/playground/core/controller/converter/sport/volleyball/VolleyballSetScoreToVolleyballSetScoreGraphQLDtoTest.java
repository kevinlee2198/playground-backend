package com.wilton.playground.core.controller.converter.sport.volleyball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballSetScoreGraphQLDto;
import com.wilton.playground.core.domain.sport.VolleyballSetScore;
import org.junit.jupiter.api.Test;

class VolleyballSetScoreToVolleyballSetScoreGraphQLDtoTest {

    private final VolleyballSetScoreToVolleyballSetScoreGraphQLDto converter =
            new VolleyballSetScoreToVolleyballSetScoreGraphQLDto();

    @Test
    void convert_mapsPointsScoredCorrectly() {
        VolleyballSetScore entity = new VolleyballSetScore();
        entity.setSetNumber(1);
        entity.setPointsScored(25);

        VolleyballSetScoreGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(25, result.pointsScored());
    }

    @Test
    void convert_zeroPointsScored() {
        VolleyballSetScore entity = new VolleyballSetScore();
        entity.setSetNumber(2);
        entity.setPointsScored(0);

        VolleyballSetScoreGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(0, result.pointsScored());
    }
}
