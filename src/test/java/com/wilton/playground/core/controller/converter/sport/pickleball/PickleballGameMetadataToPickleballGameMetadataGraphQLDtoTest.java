package com.wilton.playground.core.controller.converter.sport.pickleball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import org.junit.jupiter.api.Test;

class PickleballGameMetadataToPickleballGameMetadataGraphQLDtoTest {

    private final PickleballGameMetadataToPickleballGameMetadataGraphQLDto converter =
            new PickleballGameMetadataToPickleballGameMetadataGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        PickleballGameMetadata source = new PickleballGameMetadata();
        source.setFormat(PickleballFormat.DOUBLES);
        source.setBestOf(3);
        source.setPointsPerGame(11);
        source.setWinByTwo(true);
        source.setScoringType(PickleballScoringType.RALLY);

        PickleballGameMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(PickleballFormat.DOUBLES, result.format());
        assertEquals(3, result.bestOf());
        assertEquals(11, result.pointsPerGame());
        assertEquals(true, result.winByTwo());
        assertEquals(PickleballScoringType.RALLY, result.scoringType());
    }

    @Test
    void convert_nullOptionalFields_mapsNullValues() {
        PickleballGameMetadata source = new PickleballGameMetadata();
        source.setFormat(PickleballFormat.SINGLES);

        PickleballGameMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(PickleballFormat.SINGLES, result.format());
        assertNull(result.bestOf());
        assertNull(result.pointsPerGame());
        assertNull(result.winByTwo());
        assertNull(result.scoringType());
    }

    @Test
    void convert_sideOutScoringType_mapsCorrectly() {
        PickleballGameMetadata source = new PickleballGameMetadata();
        source.setFormat(PickleballFormat.SINGLES);
        source.setBestOf(5);
        source.setPointsPerGame(15);
        source.setWinByTwo(false);
        source.setScoringType(PickleballScoringType.SIDE_OUT);

        PickleballGameMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(PickleballScoringType.SIDE_OUT, result.scoringType());
        assertEquals(false, result.winByTwo());
        assertEquals(15, result.pointsPerGame());
        assertEquals(5, result.bestOf());
    }
}
