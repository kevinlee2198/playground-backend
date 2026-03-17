package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.controller.dto.sport.PickleballGameScoreGraphQLDto;
import com.wilton.playground.core.domain.PickleballGameScore;
import org.junit.jupiter.api.Test;

class PickleballGameScoreToPickleballGameScoreGraphQLDtoTest {

    private final PickleballGameScoreToPickleballGameScoreGraphQLDto converter =
            new PickleballGameScoreToPickleballGameScoreGraphQLDto();

    @Test
    void convert_mapsPointsScoredCorrectly() {
        PickleballGameScore source = new PickleballGameScore();
        source.setPointsScored(11);

        PickleballGameScoreGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(11, result.pointsScored());
    }

    @Test
    void convert_zeroPointsScored_mapsCorrectly() {
        PickleballGameScore source = new PickleballGameScore();
        source.setPointsScored(0);

        PickleballGameScoreGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(0, result.pointsScored());
    }

    @Test
    void convert_highScore_mapsCorrectly() {
        PickleballGameScore source = new PickleballGameScore();
        source.setPointsScored(21);

        PickleballGameScoreGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(21, result.pointsScored());
    }
}
