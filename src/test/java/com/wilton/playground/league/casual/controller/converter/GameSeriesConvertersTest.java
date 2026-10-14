package com.wilton.playground.league.casual.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import com.wilton.playground.league.shared.controller.dto.GameDefaultsInputGraphQLDto;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GameSeriesConvertersTest {

    private static final GameDefaultsInputGraphQLDto BASKETBALL_INPUT = new GameDefaultsInputGraphQLDto(
            new GameDefaultsInputGraphQLDto.Basketball(BasketballFormat.FIVE_ON_FIVE, 4), null, null, null, null, null);

    @Nested
    class CreateInput {

        @Test
        void mapsFieldsAndBuildsWgs84PointWithLongitudeAsX() {
            CreateGameSeriesRequest request = new CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest()
                    .convert(new CreateGameSeriesInputGraphQLDto(
                            99L,
                            "Tuesday Run",
                            "FREQ=WEEKLY",
                            Instant.parse("2026-04-21T23:00:00Z"),
                            90,
                            "Rec Center",
                            new CoordinatesInputGraphQLDto(40.7, -74.0),
                            SportType.BASKETBALL,
                            BASKETBALL_INPUT,
                            12));

            assertThat(request.groupId()).isEqualTo(99L);
            assertThat(request.rrule()).isEqualTo("FREQ=WEEKLY");
            assertThat(request.gameDefaults()).isEqualTo(new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));
            assertThat(request.locationGeo().getX()).isEqualTo(-74.0);
            assertThat(request.locationGeo().getY()).isEqualTo(40.7);
            assertThat(request.locationGeo().getSRID()).isEqualTo(4326);
        }

        @Test
        void absentCoordinates_leaveGeoNull() {
            CreateGameSeriesRequest request = new CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest()
                    .convert(new CreateGameSeriesInputGraphQLDto(
                            99L,
                            null,
                            "FREQ=WEEKLY",
                            Instant.parse("2026-04-21T23:00:00Z"),
                            90,
                            null,
                            null,
                            SportType.BASKETBALL,
                            BASKETBALL_INPUT,
                            null));

            assertThat(request.locationGeo()).isNull();
        }
    }

    @Nested
    class UpdateInput {

        @Test
        void omittedFieldsStayNull() {
            UpdateGameSeriesRequest request = new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L, 3L, "Renamed", null, null, null, null, null, null, null));

            assertThat(request.seriesId()).isEqualTo(300L);
            assertThat(request.expectedVersion()).isEqualTo(3L);
            assertThat(request.name()).isEqualTo("Renamed");
            assertThat(request.gameDefaults()).isNull();
            assertThat(request.locationGeo()).isNull();
        }
    }

    @Nested
    class Output {

        @Test
        void mapsSeriesIncludingCoordinatesAndSkipDates() {
            GameSeries series = new GameSeries();
            series.setId(300L);
            series.setGroupId(99L);
            series.setRrule("FREQ=WEEKLY");
            series.setDtstart(Instant.parse("2026-04-21T23:00:00Z"));
            series.setDurationMinutes(90);
            series.setSportType(SportType.BASKETBALL);
            series.setGameDefaults(new GameDefaults.Basketball(BasketballFormat.FIVE_ON_FIVE, 4));
            series.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 5)});
            series.setStatus(GameSeriesStatus.ACTIVE);
            series.setLocationGeo(GameSeriesCoordinates.toPoint(new CoordinatesInputGraphQLDto(40.7, -74.0)));

            GameSeriesGraphQLDto dto = new GameSeriesToGameSeriesGraphQLDto().convert(series);

            assertThat(dto.getId()).isEqualTo(300L);
            assertThat(dto.getGroupId()).isEqualTo(99L);
            assertThat(dto.getSkipDates()).containsExactly(LocalDate.of(2026, 5, 5));
            assertThat(dto.getLocationCoordinates().getLatitude()).isEqualTo(40.7);
            assertThat(dto.getLocationCoordinates().getLongitude()).isEqualTo(-74.0);
            assertThat(dto.getStatus()).isEqualTo(GameSeriesStatus.ACTIVE);
            assertThat(dto.getGameDefaults()).isEqualTo(series.getGameDefaults());
        }

        @Test
        void noGeo_meansNullCoordinates() {
            GameSeries series = new GameSeries();
            series.setId(300L);

            assertThat(new GameSeriesToGameSeriesGraphQLDto().convert(series).getLocationCoordinates())
                    .isNull();
        }
    }
}
