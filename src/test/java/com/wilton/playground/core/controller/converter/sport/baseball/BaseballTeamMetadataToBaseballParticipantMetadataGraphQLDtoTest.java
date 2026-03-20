package com.wilton.playground.core.controller.converter.sport.baseball;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.core.controller.dto.sport.baseball.BaseballParticipantMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import org.junit.jupiter.api.Test;

class BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDtoTest {

    private final BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto converter =
            new BaseballTeamMetadataToBaseballParticipantMetadataGraphQLDto();

    @Test
    void convert_mapsScoreCorrectly() {
        BaseballTeamMetadata source = new BaseballTeamMetadata();
        source.setScore(7);

        BaseballParticipantMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(7, result.score());
    }

    @Test
    void convert_zeroScore_mapsCorrectly() {
        BaseballTeamMetadata source = new BaseballTeamMetadata();
        source.setScore(0);

        BaseballParticipantMetadataGraphQLDto result = converter.convert(source);

        assertNotNull(result);
        assertEquals(0, result.score());
    }
}
