package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class UpdateGameInputGraphQLDtoToUpdateGameRequestTest {

    private final UpdateGameInputGraphQLDtoToUpdateGameRequest converter =
            new UpdateGameInputGraphQLDtoToUpdateGameRequest();

    @Test
    void convert_visibilityPresent_setsArgumentValue() {
        UpdateGameInputGraphQLDto input = new UpdateGameInputGraphQLDto(
                1L,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.ofNullable(GameVisibility.PROTECTED),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertTrue(result.getVisibility().isPresent());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility().value());
    }

    @Test
    void convert_visibilityOmitted_setsOmitted() {
        UpdateGameInputGraphQLDto input = new UpdateGameInputGraphQLDto(
                1L,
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

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertFalse(result.getVisibility().isPresent());
    }

    @Test
    void convert_statEntryModePresent_setsArgumentValue() {
        UpdateGameInputGraphQLDto input = new UpdateGameInputGraphQLDto(
                1L,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertTrue(result.getStatEntryMode().isPresent());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode().value());
    }

    @Test
    void convert_statEntryModeOmitted_setsOmitted() {
        UpdateGameInputGraphQLDto input = new UpdateGameInputGraphQLDto(
                1L,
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

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertFalse(result.getStatEntryMode().isPresent());
    }

    @Test
    void convert_metadataPresent_isTheUpdateOfItsSport() {
        GameMetadataUpdate.Tennis update =
                new GameMetadataUpdate.Tennis(ArgumentValue.ofNullable(null), ArgumentValue.omitted());

        assertEquals(
                ArgumentValue.ofNullable(update),
                convertMetadata(ArgumentValue.ofNullable(
                        new GameMetadataInputGraphQLDto(null, null, update, null, null, null, null))));
    }

    @Test
    void convert_metadataOmittedOrNull_staysSo() {
        assertEquals(ArgumentValue.omitted(), convertMetadata(ArgumentValue.omitted()));
        assertEquals(ArgumentValue.ofNullable(null), convertMetadata(ArgumentValue.ofNullable(null)));
    }

    private ArgumentValue<GameMetadataUpdate> convertMetadata(ArgumentValue<GameMetadataInputGraphQLDto> metadata) {
        return converter
                .convert(new UpdateGameInputGraphQLDto(
                        1L,
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        metadata,
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted()))
                .getMetadata();
    }
}
