package com.wilton.playground.core.controller.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.core.controller.dto.GameFilterInputGraphQLDto;
import com.wilton.playground.core.controller.dto.NearLocationInputGraphQLDto;
import com.wilton.playground.core.service.dto.QueryGameRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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
            GameFilterInputGraphQLDto input =
                    new GameFilterInputGraphQLDto(null, null, null, null, null, null, null, null, null);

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
            GameFilterInputGraphQLDto input =
                    new GameFilterInputGraphQLDto(null, null, null, null, null, null, null, null, nearLocation);

            QueryGameRequest result = converter.convert(input);

            assertThat(result).isNotNull();
            assertThat(result.getNearLocation()).isNotNull();
            assertThat(result.getNearLocation().latitude()).isEqualTo(37.7749);
            assertThat(result.getNearLocation().longitude()).isEqualTo(-122.4194);
            assertThat(result.getNearLocation().radiusMeters()).isEqualTo(5000.0);
        }
    }
}
