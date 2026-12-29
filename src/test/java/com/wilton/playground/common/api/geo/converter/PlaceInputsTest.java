package com.wilton.playground.common.api.geo.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.AddressInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.MapPlaceInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.OwnPlaceInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Place;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

class PlaceInputsTest {

    private record Input(PlaceInputGraphQLDto place, String court) implements HasPlaceInput {}

    @Test
    void texts_areKeptWithoutTheSpacesAroundThem_andBlankOnesAsNull() {
        Place place = PlaceInputs.toPlace(new Input(
                own(" A park ", new AddressInputGraphQLDto(" ", " Test City", "", " 12345 ", "US "), null),
                " Court 3 "));

        assertThat(place)
                .isEqualTo(new Place("A park", new Address(null, "Test City", null, "12345", "US"), null, "Court 3"));
    }

    @Test
    void aNameAlone_isAPlace_andABlankCourtIsNone() {
        assertThat(PlaceInputs.toPlace(new Input(own("A park", null, null), " ")))
                .isEqualTo(new Place("A park", null, null, null));
    }

    @Test
    void coordinates_becomeAPointWithTheLongitudeFirst() {
        Place place = PlaceInputs.toPlace(
                own(null, new AddressInputGraphQLDto(null, "Test City", null, null, "US"), coordinates(40.7, -74.0)));

        assertThat(place.geo().getX()).isEqualTo(-74.0);
        assertThat(place.geo().getY()).isEqualTo(40.7);
        assertThat(place.geo().getSRID()).isEqualTo(4326);
    }

    @Test
    void aCoordinateThatIsNotANumber_isNotValid() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(coordinates(Double.NaN, 0))).isNotEmpty();
            assertThat(validator.validate(coordinates(0, Double.NaN))).isNotEmpty();
            assertThat(validator.validate(coordinates(0, 0))).isEmpty();
        }
    }

    @Test
    void aVenue_isItsIdAndTheCourt() {
        assertThat(PlaceInputs.toPlace(new Input(new PlaceInputGraphQLDto(7L, null, null), " Court 3 ")))
                .isEqualTo(new Place(7L, null, null, null, "Court 3"));
    }

    @Test
    void aPickFromTheMap_isThePlaceSentWithIt() {
        Input input = new Input(
                new PlaceInputGraphQLDto(
                        null,
                        new MapPlaceInputGraphQLDto("an-id", new OwnPlaceInputGraphQLDto(" A park ", null, null)),
                        null),
                "Court 3");

        assertThat(PlaceInputs.toPlace(input)).isEqualTo(new Place("A park", null, null, "Court 3"));
        assertThat(input.mapPlaceId()).isEqualTo("an-id");
    }

    @Test
    void withoutAPlace_thereIsNone() {
        assertThat(PlaceInputs.toPlace(new Input(null, null))).isNull();
    }

    private static CoordinatesInputGraphQLDto coordinates(double latitude, double longitude) {
        return new CoordinatesInputGraphQLDto(latitude, longitude);
    }

    private static PlaceInputGraphQLDto own(
            String name, AddressInputGraphQLDto address, CoordinatesInputGraphQLDto coordinates) {
        return new PlaceInputGraphQLDto(null, null, new OwnPlaceInputGraphQLDto(name, address, coordinates));
    }
}
