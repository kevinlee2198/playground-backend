package com.wilton.playground.core.controller.converter.sport.volleyball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import org.junit.jupiter.api.Test;

class VolleyballGameMetadataToVolleyballGameMetadataGraphQLDtoTest {

    private final VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto converter =
            new VolleyballGameMetadataToVolleyballGameMetadataGraphQLDto();

    @Test
    void convert_mapsAllFieldsCorrectly() {
        VolleyballGameMetadata entity = new VolleyballGameMetadata();
        entity.setFormat(VolleyballFormat.INDOOR);
        entity.setBestOf(5);
        entity.setPointsPerSet(25);
        entity.setPointsPerFinalSet(15);
        entity.setWinByTwo(true);

        VolleyballGameMetadataGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(VolleyballFormat.INDOOR, result.format());
        assertEquals(5, result.bestOf());
        assertEquals(25, result.pointsPerSet());
        assertEquals(15, result.pointsPerFinalSet());
        assertEquals(true, result.winByTwo());
    }

    @Test
    void convert_beachFormat_withNullOptionalFields() {
        VolleyballGameMetadata entity = new VolleyballGameMetadata();
        entity.setFormat(VolleyballFormat.BEACH);

        VolleyballGameMetadataGraphQLDto result = converter.convert(entity);

        assertNotNull(result);
        assertEquals(VolleyballFormat.BEACH, result.format());
        assertEquals(null, result.bestOf());
        assertEquals(null, result.pointsPerSet());
        assertEquals(null, result.pointsPerFinalSet());
        assertEquals(null, result.winByTwo());
    }
}
