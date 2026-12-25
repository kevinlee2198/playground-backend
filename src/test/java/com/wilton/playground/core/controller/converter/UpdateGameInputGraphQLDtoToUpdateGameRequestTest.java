package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.core.controller.dto.UpdateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.GameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.BaseballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.BasketballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.FootballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.PickleballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.TennisGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.VolleyballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.service.dto.UpdateGameRequest;
import com.wilton.playground.core.service.dto.sport.GameMetadataUpdate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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

    private static List<ArgumentValue<Integer>> omittedNullAndAValue() {
        return List.of(ArgumentValue.omitted(), ArgumentValue.ofNullable(null), ArgumentValue.ofNullable(3));
    }

    @ParameterizedTest
    @MethodSource("omittedNullAndAValue")
    void convert_aSettingOfEachSport_staysOmittedNullOrAValue(ArgumentValue<Integer> setting) {
        ArgumentValue<Integer> points = ArgumentValue.ofNullable(21);
        ArgumentValue<Integer> finalPoints = ArgumentValue.ofNullable(15);
        ArgumentValue<Boolean> yes = ArgumentValue.ofNullable(true);
        ArgumentValue<PickleballScoringType> rally = ArgumentValue.ofNullable(PickleballScoringType.RALLY);

        assertMetadata(
                new GameMetadataUpdate.Baseball(setting),
                new GameMetadataInputGraphQLDto(
                        new BaseballGameMetadataInputGraphQLDto(setting), null, null, null, null, null));
        assertMetadata(
                new GameMetadataUpdate.Basketball(setting),
                new GameMetadataInputGraphQLDto(
                        null, new BasketballGameMetadataInputGraphQLDto(null, setting), null, null, null, null));
        assertMetadata(
                new GameMetadataUpdate.Tennis(setting, yes),
                new GameMetadataInputGraphQLDto(
                        null, null, new TennisGameMetadataInputGraphQLDto(null, setting, yes), null, null, null));
        assertMetadata(
                new GameMetadataUpdate.Football(setting),
                new GameMetadataInputGraphQLDto(
                        null, null, null, new FootballGameMetadataInputGraphQLDto(null, setting), null, null));
        assertMetadata(
                new GameMetadataUpdate.Pickleball(setting, points, yes, rally),
                new GameMetadataInputGraphQLDto(
                        null,
                        null,
                        null,
                        null,
                        new PickleballGameMetadataInputGraphQLDto(null, setting, points, yes, rally),
                        null));
        assertMetadata(
                new GameMetadataUpdate.Volleyball(setting, points, finalPoints, yes),
                new GameMetadataInputGraphQLDto(
                        null,
                        null,
                        null,
                        null,
                        null,
                        new VolleyballGameMetadataInputGraphQLDto(null, setting, points, finalPoints, yes)));
    }

    @Test
    void convert_metadataOmittedOrNull_staysSo() {
        assertEquals(ArgumentValue.omitted(), convertMetadata(ArgumentValue.omitted()));
        assertEquals(ArgumentValue.ofNullable(null), convertMetadata(ArgumentValue.ofNullable(null)));
    }

    private void assertMetadata(GameMetadataUpdate expected, GameMetadataInputGraphQLDto metadata) {
        assertEquals(ArgumentValue.ofNullable(expected), convertMetadata(ArgumentValue.ofNullable(metadata)));
    }

    private ArgumentValue<GameMetadataUpdate> convertMetadata(ArgumentValue<GameMetadataInputGraphQLDto> metadata) {
        return converter
                .convert(new UpdateGameInputGraphQLDto(
                        1L,
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted(),
                        metadata,
                        ArgumentValue.omitted(),
                        ArgumentValue.omitted()))
                .getMetadata();
    }
}
