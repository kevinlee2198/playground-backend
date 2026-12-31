package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.OwnPlaceInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameVisibility;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.CreateGameInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.core.domain.StatEntryMode;
import com.wilton.playground.core.domain.sport.VolleyballFormat;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.sport.VolleyballGameMetadataRequest;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CreateGameInputGraphQLDtoToCreateGameRequestTest {

    private static final UUID REQUEST_ID = UUID.randomUUID();
    private static final LocalDateTime START = LocalDateTime.parse("2025-06-01T12:00");
    private static final String TIME_ZONE = "America/Chicago";
    private static final VolleyballGameMetadataRequest VOLLEYBALL =
            new VolleyballGameMetadataRequest(VolleyballFormat.INDOOR, 5, 25, 15, true);
    private static final GameSportInputGraphQLDto SPORT =
            new GameSportInputGraphQLDto(null, null, null, null, null, VOLLEYBALL, null);

    private final CreateGameInputGraphQLDtoToCreateGameRequest converter =
            new CreateGameInputGraphQLDtoToCreateGameRequest();

    @Test
    void convert_everythingGiven_isInTheRequest() {
        PlaceInputGraphQLDto place =
                new PlaceInputGraphQLDto(null, null, new OwnPlaceInputGraphQLDto("A beach", null, null));

        CreateGameRequest result = converter.convert(new CreateGameInputGraphQLDto(
                REQUEST_ID,
                SPORT,
                START,
                TIME_ZONE,
                "Volleyball game",
                place,
                "Court 3",
                GameVisibility.PROTECTED,
                StatEntryMode.SELF_REPORT,
                12,
                40L));

        assertThat(result.getRequestId()).isEqualTo(REQUEST_ID);
        assertThat(result.getMetadata().sportType()).isEqualTo(SportType.VOLLEYBALL);
        assertThat(result.getMetadata()).isEqualTo(VOLLEYBALL);
        assertThat(result.getLocalStart()).isEqualTo(START);
        assertThat(result.getTimeZone()).isEqualTo(TIME_ZONE);
        assertThat(result.getDescription()).isEqualTo("Volleyball game");
        assertThat(result.getPlace()).isEqualTo(new Place("A beach", null, null, "Court 3"));
        assertThat(result.getVisibility()).isEqualTo(GameVisibility.PROTECTED);
        assertThat(result.getStatEntryMode()).isEqualTo(StatEntryMode.SELF_REPORT);
        assertThat(result.getPlaces()).isEqualTo(12);
        assertThat(result.getGroupId()).isEqualTo(40L);
    }

    @Test
    void convert_onlyAGroupGiven_isForTheGroupAlone() {
        CreateGameRequest result = converter.convert(onlyIn(40L));

        assertThat(result.getVisibility()).isEqualTo(GameVisibility.PRIVATE);
    }

    private static CreateGameInputGraphQLDto onlyIn(Long groupId) {
        return new CreateGameInputGraphQLDto(
                REQUEST_ID, SPORT, START, TIME_ZONE, null, null, null, null, null, null, groupId);
    }

    @Test
    void convert_nothingOptionalGiven_isPublicAndOpen() {
        CreateGameRequest result = converter.convert(onlyIn(null));

        assertThat(result.getDescription()).isNull();
        assertThat(result.getPlace()).isNull();
        assertThat(result.getVisibility()).isEqualTo(GameVisibility.PUBLIC);
        assertThat(result.getStatEntryMode()).isEqualTo(StatEntryMode.OPEN);
    }
}
