package com.wilton.playground.common.api;

import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import jakarta.validation.constraints.AssertTrue;
import org.springframework.util.StringUtils;

public interface HasPlaceInput {

    PlaceInputGraphQLDto place();

    String court();

    /** Null without a place, and for one that was not picked on the map. */
    default String mapPlaceId() {
        return place() == null ? null : place().mapPlaceId();
    }

    @AssertTrue
    default boolean isCourtOnlyWithAPlace() {
        return !StringUtils.hasText(court()) || place() != null;
    }
}
