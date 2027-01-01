package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.controller.dto.NearLocationInputGraphQLDto;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockitoAnnotations;

class GameFilterInputGraphQLDtoToQueryGameRequestTest {

    private GameFilterInputGraphQLDtoToQueryGameRequest converter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        converter = new GameFilterInputGraphQLDtoToQueryGameRequest();
    }

    @Nested
    class WhenNearLocationIsNull {

        @Test
        void convert_nearLocationFieldsAreAllNull() {
            GameFilterInputGraphQLDto input = GameFilterInputGraphQLDto.empty();

            QueryGameRequest result = converter.convert(input);

            assertThat(result).isNotNull();
            assertThat(result.getNearLocation()).isNull();
        }
    }

    @Nested
    class WhenNearLocationIsProvided {

        @Test
        void convert_nearLocationFieldsAreMappedCorrectly() {
            NearLocationInputGraphQLDto nearLocation = new NearLocationInputGraphQLDto(37.7749, -122.4194, 5000.0);
            GameFilterInputGraphQLDto input = new GameFilterInputGraphQLDto(
                    null, null, null, null, null, null, null, null, null, null, null, nearLocation, null);

            QueryGameRequest result = converter.convert(input);

            assertThat(result).isNotNull();
            assertThat(result.getNearLocation()).isNotNull();
            assertThat(result.getNearLocation().latitude()).isEqualTo(37.7749);
            assertThat(result.getNearLocation().longitude()).isEqualTo(-122.4194);
            assertThat(result.getNearLocation().radiusMeters()).isEqualTo(5000.0);
        }

        @ParameterizedTest
        @CsvSource({"-90, -180, 160", "90, 180, 160934"})
        void theEndsOfTheRanges_areValid(double latitude, double longitude, double radiusMeters) {
            assertThat(invalidFields(latitude, longitude, radiusMeters)).isEmpty();
        }

        @ParameterizedTest
        @CsvSource({
            "-90.001, 0, 1000, latitude",
            "90.001, 0, 1000, latitude",
            "NaN, 0, 1000, latitude",
            "0, -180.001, 1000, longitude",
            "0, 180.001, 1000, longitude",
            "0, NaN, 1000, longitude",
            "0, 0, 159.999, radiusMeters",
            "0, 0, 160934.001, radiusMeters",
            "0, 0, NaN, radiusMeters"
        })
        void justOutsideARange_orNotANumber_isNotValid(
                double latitude, double longitude, double radiusMeters, String field) {
            assertThat(invalidFields(latitude, longitude, radiusMeters)).containsOnly("nearLocation." + field);
        }

        private static List<String> invalidFields(double latitude, double longitude, double radiusMeters) {
            GameFilterInputGraphQLDto input = new GameFilterInputGraphQLDto(
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    new NearLocationInputGraphQLDto(latitude, longitude, radiusMeters),
                    null);
            try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
                return factory.getValidator().validate(input).stream()
                        .map(violation -> violation.getPropertyPath().toString())
                        .toList();
            }
        }
    }
}
