package com.wilton.playground.league.casual.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.RecurrenceEndInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.WeeklyRecurrenceInputGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class GameSeriesConvertersTest {

    private static final BasketballGameMetadataRequest BASKETBALL =
            new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4);

    private static final GameSportInputGraphQLDto BASKETBALL_INPUT =
            new GameSportInputGraphQLDto(null, BASKETBALL, null, null, null, null, null);

    @Nested
    class CreateInput {

        @Test
        void mapsFieldsAndBuildsWgs84PointWithLongitudeAsX() {
            CreateGameSeriesRequest request = new CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest()
                    .convert(new CreateGameSeriesInputGraphQLDto(
                            99L,
                            "Tuesday Run",
                            new WeeklyRecurrenceInputGraphQLDto(
                                    2,
                                    Set.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
                                    new RecurrenceEndInputGraphQLDto(null, 10)),
                            LocalDateTime.parse("2026-04-21T19:00"),
                            90,
                            "Rec Center",
                            new CoordinatesInputGraphQLDto(40.7, -74.0),
                            BASKETBALL_INPUT,
                            12));

            assertThat(request.groupId()).isEqualTo(99L);
            assertThat(request.recurrence())
                    .isEqualTo(new WeeklyRecurrence(2, Set.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), null, 10));
            assertThat(request.gameDefaults()).isEqualTo(BASKETBALL);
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
                            new WeeklyRecurrenceInputGraphQLDto(1, null, null),
                            LocalDateTime.parse("2026-04-21T19:00"),
                            90,
                            null,
                            null,
                            BASKETBALL_INPUT,
                            null));

            assertThat(request.locationGeo()).isNull();
            assertThat(request.recurrence()).isEqualTo(new WeeklyRecurrence(1, Set.of(), null, null));
        }
    }

    @Nested
    class UpdateInput {

        private UpdateGameSeriesRequest convert(ArgumentValue<WeeklyRecurrenceInputGraphQLDto> recurrence) {
            return new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L, 3L, "Renamed", recurrence, null, null, null, null, null, null));
        }

        @Test
        void omittedFieldsStayNull() {
            UpdateGameSeriesRequest request = convert(ArgumentValue.omitted());

            assertThat(request.seriesId()).isEqualTo(300L);
            assertThat(request.expectedVersion()).isEqualTo(3L);
            assertThat(request.name()).isEqualTo("Renamed");
            assertThat(request.recurrence().isOmitted()).isTrue();
            assertThat(request.gameDefaults()).isNull();
            assertThat(request.locationGeo()).isNull();
        }

        @Test
        void suppliedDefaults_areTheirSettings() {
            UpdateGameSeriesRequest request = new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L, null, null, ArgumentValue.omitted(), null, null, null, null, BASKETBALL_INPUT, null));

            assertThat(request.gameDefaults()).isEqualTo(BASKETBALL);
        }

        @Test
        void explicitNullRecurrence_staysExplicitNull() {
            assertThat(convert(ArgumentValue.ofNullable(null)).recurrence().isEmpty())
                    .isTrue();
        }

        @Test
        void suppliedRecurrence_isConverted() {
            UpdateGameSeriesRequest request = convert(ArgumentValue.ofNullable(new WeeklyRecurrenceInputGraphQLDto(
                    1, Set.of(DayOfWeek.MONDAY), new RecurrenceEndInputGraphQLDto(LocalDate.of(2026, 12, 31), null))));

            assertThat(request.recurrence().value())
                    .isEqualTo(new WeeklyRecurrence(1, Set.of(DayOfWeek.MONDAY), LocalDate.of(2026, 12, 31), null));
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
            series.setDtstart(LocalDateTime.parse("2026-04-21T19:00"));
            series.setDurationMinutes(90);
            series.setSportType(SportType.BASKETBALL);
            series.setGameDefaults(BASKETBALL);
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
