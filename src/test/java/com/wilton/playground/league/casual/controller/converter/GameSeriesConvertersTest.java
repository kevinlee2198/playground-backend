package com.wilton.playground.league.casual.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.OwnPlaceInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import com.wilton.playground.core.domain.sport.BasketballFormat;
import com.wilton.playground.core.service.dto.sport.BasketballGameMetadataRequest;
import com.wilton.playground.league.casual.controller.dto.CreateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.GameSeriesGraphQLDto;
import com.wilton.playground.league.casual.controller.dto.UpdateGameSeriesInputGraphQLDto;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.graphql.data.ArgumentValue;

class GameSeriesConvertersTest {

    private static final UUID REQUEST_ID = UUID.fromString("6f1c2f5e-3d0a-4a58-9a53-0f3a5b8f7c11");
    private static final LocalDate FIRST_DAY = LocalDate.of(2026, 4, 21);
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 12, 31);
    private static final LocalTime SEVEN = LocalTime.of(19, 0);

    private static final BasketballGameMetadataRequest BASKETBALL =
            new BasketballGameMetadataRequest(BasketballFormat.FIVE_ON_FIVE, 4);

    private static final GameSportInputGraphQLDto BASKETBALL_INPUT =
            new GameSportInputGraphQLDto(null, BASKETBALL, null, null, null, null, null);

    private static final PlaceInputGraphQLDto REC_CENTER =
            new PlaceInputGraphQLDto(null, null, new OwnPlaceInputGraphQLDto("Rec Center", null, null));

    @Nested
    class CreateInput {

        @Test
        void mapsFields() {
            assertThat(convert(REC_CENTER, " Court 3 "))
                    .isEqualTo(new CreateGameSeriesRequest(
                            REQUEST_ID,
                            99L,
                            "Tuesday Run",
                            2,
                            List.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
                            FIRST_DAY,
                            LAST_DAY,
                            SEVEN,
                            90,
                            12,
                            new Place("Rec Center", null, null, "Court 3"),
                            BASKETBALL,
                            null));
        }

        @Test
        void anAbsentPlace_isNull() {
            assertThat(convert(null, null).place()).isNull();
        }

        private CreateGameSeriesRequest convert(PlaceInputGraphQLDto place, String court) {
            return new CreateGameSeriesInputGraphQLDtoToCreateGameSeriesRequest()
                    .convert(new CreateGameSeriesInputGraphQLDto(
                            REQUEST_ID,
                            99L,
                            "Tuesday Run",
                            2,
                            List.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY),
                            FIRST_DAY,
                            LAST_DAY,
                            SEVEN,
                            90,
                            12,
                            place,
                            court,
                            BASKETBALL_INPUT,
                            null));
        }
    }

    @Nested
    class UpdateInput {

        @Test
        void omittedFieldsStayAbsent() {
            UpdateGameSeriesRequest request = new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L,
                            ArgumentValue.omitted(),
                            null,
                            null,
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            null));

            assertThat(request)
                    .isEqualTo(new UpdateGameSeriesRequest(
                            300L,
                            ArgumentValue.omitted(),
                            null,
                            null,
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            null));
        }

        @Test
        void whatIsSent_isConverted_andAnExplicitNullStaysOne() {
            UpdateGameSeriesRequest sent = convert(
                    ArgumentValue.ofNullable(6),
                    ArgumentValue.ofNullable(REC_CENTER),
                    ArgumentValue.ofNullable(" Court 3 "));
            UpdateGameSeriesRequest cleared = convert(
                    ArgumentValue.ofNullable(null), ArgumentValue.ofNullable(null), ArgumentValue.ofNullable(" "));

            assertThat(sent.startTime()).isEqualTo(SEVEN);
            assertThat(sent.durationMinutes()).isEqualTo(60);
            assertThat(sent.gameDefaults()).isEqualTo(BASKETBALL);
            assertThat(sent.places().value()).isEqualTo(6);
            assertThat(sent.place().value()).isEqualTo(new Place("Rec Center", null, null, null));
            assertThat(sent.court().value()).isEqualTo("Court 3");
            assertThat(cleared.places().isEmpty()).isTrue();
            assertThat(cleared.place().isEmpty()).isTrue();
            assertThat(cleared.court().isEmpty()).isTrue();
        }

        private UpdateGameSeriesRequest convert(
                ArgumentValue<Integer> places, ArgumentValue<PlaceInputGraphQLDto> place, ArgumentValue<String> court) {
            return new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L, ArgumentValue.omitted(), SEVEN, 60, places, place, court, BASKETBALL_INPUT));
        }
    }

    @Nested
    class Output {

        @Test
        void mapsTheSeries() {
            GameSeries series = series();
            series.setPlace(new Place("Rec Center", null, null, "Court 3"));

            GameSeriesGraphQLDto dto = new GameSeriesToGameSeriesGraphQLDto().convert(series);

            assertThat(dto.getId()).isEqualTo(300L);
            assertThat(dto.getGroupId()).isEqualTo(99L);
            assertThat(dto.getName()).isEqualTo("Tuesday Run");
            assertThat(dto.getEveryWeeks()).isEqualTo(2);
            assertThat(dto.getDays()).containsExactly(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY);
            assertThat(dto.getFirstDay()).isEqualTo(FIRST_DAY);
            assertThat(dto.getLastDay()).isEqualTo(LAST_DAY);
            assertThat(dto.getStartTime()).isEqualTo(SEVEN);
            assertThat(dto.getDurationMinutes()).isEqualTo(90);
            assertThat(dto.getPlaces()).isEqualTo(12);
            assertThat(dto.getPlace()).isEqualTo(series.getPlace());
            assertThat(dto.getCourt()).isEqualTo("Court 3");
            assertThat(dto.getSportType()).isEqualTo(SportType.BASKETBALL);
            assertThat(dto.getGameDefaults()).isEqualTo(BASKETBALL);
            assertThat(dto.getSkipDates()).containsExactly(LocalDate.of(2026, 5, 5));
        }

        @Test
        void withoutAPlace_placeAndCourtAreNull() {
            GameSeriesGraphQLDto dto = new GameSeriesToGameSeriesGraphQLDto().convert(series());

            assertThat(dto.getPlace()).isNull();
            assertThat(dto.getCourt()).isNull();
        }

        private static GameSeries series() {
            GameSeries series = new GameSeries();
            series.setId(300L);
            series.setGroupId(99L);
            series.setName("Tuesday Run");
            series.setEveryWeeks(2);
            series.setDays(new DayOfWeek[] {DayOfWeek.TUESDAY, DayOfWeek.THURSDAY});
            series.setFirstDay(FIRST_DAY);
            series.setLastDay(LAST_DAY);
            series.setStartTime(SEVEN);
            series.setDurationMinutes(90);
            series.setPlaces(12);
            series.setSportType(SportType.BASKETBALL);
            series.setGameDefaults(BASKETBALL);
            series.setSkipDates(new LocalDate[] {LocalDate.of(2026, 5, 5)});
            return series;
        }
    }
}
