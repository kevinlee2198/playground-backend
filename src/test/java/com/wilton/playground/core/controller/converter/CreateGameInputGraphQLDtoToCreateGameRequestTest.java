package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.common.core.GameVisibility;
import com.wilton.playground.common.core.SportType;
import com.wilton.playground.common.core.StatEntryMode;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateBaseballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateBaseballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateBasketballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateBasketballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateFootballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateFootballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreatePickleballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreatePickleballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateTennisGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.CreateTennisGameMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.BasketballFormat;
import com.wilton.playground.core.domain.FootballFormat;
import com.wilton.playground.core.domain.PickleballFormat;
import com.wilton.playground.core.domain.PickleballScoringType;
import com.wilton.playground.core.domain.TennisFormat;
import com.wilton.playground.core.service.dto.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class CreateGameInputGraphQLDtoToCreateGameRequestTest {

    private final CreateGameInputGraphQLDtoToCreateGameRequest converter =
            new CreateGameInputGraphQLDtoToCreateGameRequest();

    private static final Instant START = Instant.parse("2025-06-01T12:00:00Z");

    @Test
    void convert_basketball_setsVisibilityWhenProvided() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball =
                new CreateBasketballGameInputGraphQLDto(START, null, metadata, null, GameVisibility.PROTECTED, null);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.BASKETBALL, result.getSportType());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
    }

    @Test
    void convert_basketball_defaultsVisibilityWhenNull() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball =
                new CreateBasketballGameInputGraphQLDto(START, null, metadata, null, null, null);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(GameVisibility.PUBLIC, result.getVisibility());
    }

    @Test
    void convert_basketball_setsStatEntryModeWhenProvided() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball =
                new CreateBasketballGameInputGraphQLDto(START, null, metadata, null, null, StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_basketball_defaultsStatEntryModeWhenNull() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball =
                new CreateBasketballGameInputGraphQLDto(START, null, metadata, null, null, null);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(StatEntryMode.OPEN, result.getStatEntryMode());
    }

    @Test
    void convert_football_setsVisibilityAndStatEntryMode() {
        CreateFootballGameMetadataInputGraphQLDto metadata =
                new CreateFootballGameMetadataInputGraphQLDto(FootballFormat.FLAG_FOOTBALL, 4);
        CreateFootballGameInputGraphQLDto football = new CreateFootballGameInputGraphQLDto(
                START, null, metadata, null, GameVisibility.PROTECTED, StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, football, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.FOOTBALL, result.getSportType());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_tennis_setsVisibilityAndStatEntryMode() {
        CreateTennisGameMetadataInputGraphQLDto metadata =
                new CreateTennisGameMetadataInputGraphQLDto(TennisFormat.SINGLES, 3, true);
        CreateTennisGameInputGraphQLDto tennis = new CreateTennisGameInputGraphQLDto(
                START, null, metadata, null, GameVisibility.PROTECTED, StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, null, tennis, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.TENNIS, result.getSportType());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_pickleball_setsVisibilityAndStatEntryMode() {
        CreatePickleballGameMetadataInputGraphQLDto metadata = new CreatePickleballGameMetadataInputGraphQLDto(
                PickleballFormat.DOUBLES, 3, 11, true, PickleballScoringType.RALLY);
        CreatePickleballGameInputGraphQLDto pickleball = new CreatePickleballGameInputGraphQLDto(
                START, null, metadata, null, GameVisibility.PROTECTED, StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, null, null, pickleball);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.PICKLEBALL, result.getSportType());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_baseball_setsSportTypeAndInnings() {
        CreateBaseballGameMetadataInputGraphQLDto metadata = new CreateBaseballGameMetadataInputGraphQLDto(9);
        CreateBaseballGameInputGraphQLDto baseball = new CreateBaseballGameInputGraphQLDto(
                START, null, metadata, null, GameVisibility.PUBLIC, StatEntryMode.OPEN);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(baseball, null, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.BASEBALL, result.getSportType());
        assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        assertEquals(StatEntryMode.OPEN, result.getStatEntryMode());
        assertNotNull(result.getMetadata());
        assertEquals(BaseballGameMetadataRequest.class, result.getMetadata().getClass());
        assertEquals(9, ((BaseballGameMetadataRequest) result.getMetadata()).innings());
    }
}
