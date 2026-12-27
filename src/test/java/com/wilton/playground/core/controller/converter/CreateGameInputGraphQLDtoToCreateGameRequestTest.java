package com.wilton.playground.core.controller.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.CreateBaseballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.baseball.CreateBaseballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.CreateBasketballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.basketball.CreateBasketballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.CreateFootballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.football.CreateFootballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.CreatePickleballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.pickleball.CreatePickleballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.CreateTennisGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.tennis.CreateTennisGameMetadataInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.CreateVolleyballGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.sport.volleyball.CreateVolleyballGameMetadataInputGraphQLDto;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.domain.sport.FootballFormat;
import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import com.wilton.playground.core.domain.sport.TennisFormat;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.BaseballGameMetadataRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CreateGameInputGraphQLDtoToCreateGameRequestTest {

    private final CreateGameInputGraphQLDtoToCreateGameRequest converter =
            new CreateGameInputGraphQLDtoToCreateGameRequest();

    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final LocalDateTime START = LocalDateTime.parse("2025-06-01T12:00");
    private static final String TIME_ZONE = "America/Chicago";

    @Test
    void convert_basketball_setsVisibilityWhenProvided() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball = new CreateBasketballGameInputGraphQLDto(
                REQUEST_ID, START, TIME_ZONE, null, metadata, null, GameVisibility.PROTECTED, null);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.BASKETBALL, result.getSportType());
        assertEquals(REQUEST_ID, result.getRequestId());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
    }

    @Test
    void convert_basketball_defaultsVisibilityWhenNull() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball =
                new CreateBasketballGameInputGraphQLDto(REQUEST_ID, START, TIME_ZONE, null, metadata, null, null, null);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(GameVisibility.PUBLIC, result.getVisibility());
    }

    @Test
    void convert_basketball_setsStatEntryModeWhenProvided() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball = new CreateBasketballGameInputGraphQLDto(
                REQUEST_ID, START, TIME_ZONE, null, metadata, null, null, StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_basketball_defaultsStatEntryModeWhenNull() {
        CreateBasketballGameMetadataInputGraphQLDto metadata =
                new CreateBasketballGameMetadataInputGraphQLDto(BasketballFormat.FIVE_ON_FIVE, 4);
        CreateBasketballGameInputGraphQLDto basketball =
                new CreateBasketballGameInputGraphQLDto(REQUEST_ID, START, TIME_ZONE, null, metadata, null, null, null);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, basketball, null, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(StatEntryMode.OPEN, result.getStatEntryMode());
    }

    @Test
    void convert_football_setsVisibilityAndStatEntryMode() {
        CreateFootballGameMetadataInputGraphQLDto metadata =
                new CreateFootballGameMetadataInputGraphQLDto(FootballFormat.FLAG_FOOTBALL, 4);
        CreateFootballGameInputGraphQLDto football = new CreateFootballGameInputGraphQLDto(
                REQUEST_ID,
                START,
                TIME_ZONE,
                null,
                metadata,
                null,
                GameVisibility.PROTECTED,
                StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, football, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.FOOTBALL, result.getSportType());
        assertEquals(REQUEST_ID, result.getRequestId());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_tennis_setsVisibilityAndStatEntryMode() {
        CreateTennisGameMetadataInputGraphQLDto metadata =
                new CreateTennisGameMetadataInputGraphQLDto(TennisFormat.SINGLES, 3, true);
        CreateTennisGameInputGraphQLDto tennis = new CreateTennisGameInputGraphQLDto(
                REQUEST_ID,
                START,
                TIME_ZONE,
                null,
                metadata,
                null,
                GameVisibility.PROTECTED,
                StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, null, tennis, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.TENNIS, result.getSportType());
        assertEquals(REQUEST_ID, result.getRequestId());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_pickleball_setsVisibilityAndStatEntryMode() {
        CreatePickleballGameMetadataInputGraphQLDto metadata = new CreatePickleballGameMetadataInputGraphQLDto(
                PickleballFormat.DOUBLES, 3, 11, true, PickleballScoringType.RALLY);
        CreatePickleballGameInputGraphQLDto pickleball = new CreatePickleballGameInputGraphQLDto(
                REQUEST_ID,
                START,
                TIME_ZONE,
                null,
                metadata,
                null,
                GameVisibility.PROTECTED,
                StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, null, null, pickleball, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.PICKLEBALL, result.getSportType());
        assertEquals(REQUEST_ID, result.getRequestId());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
    }

    @Test
    void convert_baseball_setsSportTypeAndInnings() {
        CreateBaseballGameMetadataInputGraphQLDto metadata = new CreateBaseballGameMetadataInputGraphQLDto(9);
        CreateBaseballGameInputGraphQLDto baseball = new CreateBaseballGameInputGraphQLDto(
                REQUEST_ID, START, TIME_ZONE, null, metadata, null, GameVisibility.PUBLIC, StatEntryMode.OPEN);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(baseball, null, null, null, null, null);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.BASEBALL, result.getSportType());
        assertEquals(REQUEST_ID, result.getRequestId());
        assertEquals(GameVisibility.PUBLIC, result.getVisibility());
        assertEquals(StatEntryMode.OPEN, result.getStatEntryMode());
        assertNotNull(result.getMetadata());
        assertEquals(BaseballGameMetadataRequest.class, result.getMetadata().getClass());
        assertEquals(9, ((BaseballGameMetadataRequest) result.getMetadata()).innings());
    }

    @Test
    void convert_volleyball_setsSportTypeAndMetadata() {
        CreateVolleyballGameMetadataInputGraphQLDto metadata =
                new CreateVolleyballGameMetadataInputGraphQLDto(VolleyballFormat.INDOOR, 5, 25, 15, true);
        CreateVolleyballGameInputGraphQLDto volleyball = new CreateVolleyballGameInputGraphQLDto(
                REQUEST_ID,
                START,
                TIME_ZONE,
                "Volleyball game",
                metadata,
                null,
                GameVisibility.PROTECTED,
                StatEntryMode.SELF_REPORT);
        CreateGameInputGraphQLDto input = new CreateGameInputGraphQLDto(null, null, null, null, null, volleyball);

        CreateGameRequest result = converter.convert(input);

        assertNotNull(result);
        assertEquals(SportType.VOLLEYBALL, result.getSportType());
        assertEquals(REQUEST_ID, result.getRequestId());
        assertEquals(GameVisibility.PROTECTED, result.getVisibility());
        assertEquals(StatEntryMode.SELF_REPORT, result.getStatEntryMode());
        assertEquals(START, result.getLocalStart());
        assertEquals(TIME_ZONE, result.getTimeZone());
        assertEquals("Volleyball game", result.getDescription());
        assertNotNull(result.getMetadata());
        assertEquals(VolleyballGameMetadataRequest.class, result.getMetadata().getClass());
        VolleyballGameMetadataRequest volleyballMetadata = (VolleyballGameMetadataRequest) result.getMetadata();
        assertEquals(VolleyballFormat.INDOOR, volleyballMetadata.format());
        assertEquals(5, volleyballMetadata.bestOf());
        assertEquals(25, volleyballMetadata.pointsPerSet());
        assertEquals(15, volleyballMetadata.pointsPerFinalSet());
        assertEquals(true, volleyballMetadata.winByTwo());
    }
}
