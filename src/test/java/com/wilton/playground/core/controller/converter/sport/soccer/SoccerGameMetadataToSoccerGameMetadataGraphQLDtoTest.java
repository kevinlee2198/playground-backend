package com.wilton.playground.core.controller.converter.sport.soccer;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.controller.dto.sport.soccer.SoccerGameMetadataGraphQLDto;
import com.wilton.playground.core.domain.sport.SoccerFormat;
import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import org.junit.jupiter.api.Test;

class SoccerGameMetadataToSoccerGameMetadataGraphQLDtoTest {

    private final SoccerGameMetadataToSoccerGameMetadataGraphQLDto converter =
            new SoccerGameMetadataToSoccerGameMetadataGraphQLDto();

    @Test
    void convert_everyRuleChosen() {
        SoccerGameMetadata entity = new SoccerGameMetadata();
        entity.setFormat(SoccerFormat.ELEVEN_ON_ELEVEN);
        entity.setPeriods(2);
        entity.setMinutesPerPeriod(45);

        assertThat(converter.convert(entity))
                .isEqualTo(new SoccerGameMetadataGraphQLDto(SoccerFormat.ELEVEN_ON_ELEVEN, 2, 45));
    }

    @Test
    void convert_noRuleChosen() {
        SoccerGameMetadata entity = new SoccerGameMetadata();
        entity.setFormat(SoccerFormat.FIVE_ON_FIVE);

        assertThat(converter.convert(entity))
                .isEqualTo(new SoccerGameMetadataGraphQLDto(SoccerFormat.FIVE_ON_FIVE, null, null));
    }
}
