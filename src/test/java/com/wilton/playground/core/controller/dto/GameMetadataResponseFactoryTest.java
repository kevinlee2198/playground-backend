package com.wilton.playground.core.controller.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.domain.sport.TennisFormat;
import org.junit.jupiter.api.Test;

class GameMetadataResponseFactoryTest {

    private final GameMetadataResponseFactory factory = new GameMetadataResponseFactory();

    @Test
    void tennisRulesNobodyChose_areNull() {
        assertThat(factory.tennisMetadata(TennisFormat.SINGLES, null, null))
                .hasFieldOrPropertyWithValue("format", TennisFormat.SINGLES)
                .hasFieldOrPropertyWithValue("bestOf", null)
                .hasFieldOrPropertyWithValue("tiebreakFinalSet", null);
    }
}
