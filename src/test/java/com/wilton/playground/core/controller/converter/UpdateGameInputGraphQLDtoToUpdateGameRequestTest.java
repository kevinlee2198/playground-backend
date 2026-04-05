package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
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
                ArgumentValue.ofNullable(GameVisibility.PROTECTED),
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
                ArgumentValue.ofNullable(StatEntryMode.SELF_REPORT));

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
                ArgumentValue.omitted());

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertFalse(result.getStatEntryMode().isPresent());
    }

    @Test
    void convert_baseballMetadata_mapsInnings() {
        BaseballGameMetadataInputGraphQLDto baseballMetadata = new BaseballGameMetadataInputGraphQLDto(9);
        GameMetadataInputGraphQLDto metadata =
                new GameMetadataInputGraphQLDto(baseballMetadata, null, null, null, null, null);
        UpdateGameInputGraphQLDto input = new UpdateGameInputGraphQLDto(
                1L,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.ofNullable(metadata),
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertTrue(result.getMetadata().isPresent());
        assertNotNull(result.getMetadata().value());
        assertEquals(
                BaseballGameMetadataRequest.class, result.getMetadata().value().getClass());
        assertEquals(9, ((BaseballGameMetadataRequest) result.getMetadata().value()).innings());
    }

    @Test
    void convert_volleyballMetadata_mapsAllFields() {
        VolleyballGameMetadataInputGraphQLDto volleyballMetadata =
                new VolleyballGameMetadataInputGraphQLDto(VolleyballFormat.BEACH, 3, 21, 15, false);
        GameMetadataInputGraphQLDto metadata =
                new GameMetadataInputGraphQLDto(null, null, null, null, null, volleyballMetadata);
        UpdateGameInputGraphQLDto input = new UpdateGameInputGraphQLDto(
                1L,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.ofNullable(metadata),
                ArgumentValue.omitted(),
                ArgumentValue.omitted());

        UpdateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertTrue(result.getMetadata().isPresent());
        assertNotNull(result.getMetadata().value());
        assertEquals(
                VolleyballGameMetadataRequest.class,
                result.getMetadata().value().getClass());
        VolleyballGameMetadataRequest volleyballResult =
                (VolleyballGameMetadataRequest) result.getMetadata().value();
        assertEquals(VolleyballFormat.BEACH, volleyballResult.format());
        assertEquals(3, volleyballResult.bestOf());
        assertEquals(21, volleyballResult.pointsPerSet());
        assertEquals(15, volleyballResult.pointsPerFinalSet());
        assertEquals(false, volleyballResult.winByTwo());
    }
}
