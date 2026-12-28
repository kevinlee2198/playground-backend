package com.wilton.playground.league.casual.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.OwnPlaceInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Place;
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

    private static final PlaceInputGraphQLDto REC_CENTER =
            new PlaceInputGraphQLDto(new OwnPlaceInputGraphQLDto("Rec Center", null, null));

    @Nested
    class CreateInput {

        @Test
        void mapsFields() {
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
                            REC_CENTER,
                            " Court 3 ",
                            BASKETBALL_INPUT,
                            12));

            assertThat(request.groupId()).isEqualTo(99L);
            assertThat(request.recurrence())
                    .isEqualTo(new WeeklyRecurrence(2, Set.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), null, 10));
            assertThat(request.gameDefaults()).isEqualTo(BASKETBALL);
            assertThat(request.place()).isEqualTo(new Place("Rec Center", null, null, "Court 3"));
        }

        @Test
        void anAbsentPlace_isNull() {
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

            assertThat(request.place()).isNull();
            assertThat(request.recurrence()).isEqualTo(new WeeklyRecurrence(1, Set.of(), null, null));
        }
    }

    @Nested
    class UpdateInput {

        private UpdateGameSeriesRequest convert(ArgumentValue<WeeklyRecurrenceInputGraphQLDto> recurrence) {
            return new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L,
                            3L,
                            "Renamed",
                            recurrence,
                            null,
                            null,
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            null,
                            null));
        }

        @Test
        void omittedFieldsStayNull() {
            UpdateGameSeriesRequest request = convert(ArgumentValue.omitted());

            assertThat(request.seriesId()).isEqualTo(300L);
            assertThat(request.expectedVersion()).isEqualTo(3L);
            assertThat(request.name()).isEqualTo("Renamed");
            assertThat(request.recurrence().isOmitted()).isTrue();
            assertThat(request.gameDefaults()).isNull();
            assertThat(request.place().isOmitted()).isTrue();
            assertThat(request.court().isOmitted()).isTrue();
        }

        @Test
        void aPlaceAndACourt_areConverted_andAnExplicitNullStaysOne() {
            UpdateGameSeriesRequest sent =
                    convert(ArgumentValue.ofNullable(REC_CENTER), ArgumentValue.ofNullable(" Court 3 "));
            UpdateGameSeriesRequest cleared = convert(ArgumentValue.ofNullable(null), ArgumentValue.ofNullable(" "));

            assertThat(sent.place().value()).isEqualTo(new Place("Rec Center", null, null, null));
            assertThat(sent.court().value()).isEqualTo("Court 3");
            assertThat(cleared.place().isEmpty()).isTrue();
            assertThat(cleared.court().isEmpty()).isTrue();
        }

        private UpdateGameSeriesRequest convert(
                ArgumentValue<PlaceInputGraphQLDto> place, ArgumentValue<String> court) {
            return new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L, null, null, ArgumentValue.omitted(), null, null, place, court, null, null));
        }

        @Test
        void suppliedDefaults_areTheirSettings() {
            UpdateGameSeriesRequest request = new UpdateGameSeriesInputGraphQLDtoToUpdateGameSeriesRequest()
                    .convert(new UpdateGameSeriesInputGraphQLDto(
                            300L,
                            null,
                            null,
                            ArgumentValue.omitted(),
                            null,
                            null,
                            ArgumentValue.omitted(),
                            ArgumentValue.omitted(),
                            BASKETBALL_INPUT,
                            null));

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
        void mapsSeriesIncludingItsPlaceAndSkipDates() {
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
            series.setPlace(new Place("Rec Center", null, null, "Court 3"));

            GameSeriesGraphQLDto dto = new GameSeriesToGameSeriesGraphQLDto().convert(series);

            assertThat(dto.getId()).isEqualTo(300L);
            assertThat(dto.getGroupId()).isEqualTo(99L);
            assertThat(dto.getSkipDates()).containsExactly(LocalDate.of(2026, 5, 5));
            assertThat(dto.getPlace()).isEqualTo(new PlaceGraphQLDto("Rec Center", null, null));
            assertThat(dto.getCourt()).isEqualTo("Court 3");
            assertThat(dto.getStatus()).isEqualTo(GameSeriesStatus.ACTIVE);
            assertThat(dto.getGameDefaults()).isEqualTo(series.getGameDefaults());
        }

        @Test
        void withoutAPlace_placeAndCourtAreNull() {
            GameSeriesGraphQLDto dto = new GameSeriesToGameSeriesGraphQLDto().convert(new GameSeries());

            assertThat(dto.getPlace()).isNull();
            assertThat(dto.getCourt()).isNull();
        }
    }
}
