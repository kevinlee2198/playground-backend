package com.wilton.playground.common.api.geo.dto;

import com.wilton.playground.common.domain.geo.Place;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import org.springframework.util.StringUtils;

public record OwnPlaceInputGraphQLDto(
        @Size(max = Place.MAX_NAME_LENGTH) String name,
        @Valid AddressInputGraphQLDto address,
        @Valid CoordinatesInputGraphQLDto coordinates) {

    @AssertTrue
    public boolean isNamedOrWithAnAddress() {
        return StringUtils.hasText(name) || address != null;
    }

    @AssertTrue
    public boolean isPointOnlyWithAnAddress() {
        return coordinates == null || address != null;
    }
}
