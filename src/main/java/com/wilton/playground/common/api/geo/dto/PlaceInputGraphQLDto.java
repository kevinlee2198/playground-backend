package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.Valid;

public record PlaceInputGraphQLDto(
        Long venueId,
        @Valid MapPlaceInputGraphQLDto map,
        @Valid OwnPlaceInputGraphQLDto own) {

    /** Null for a place that was not picked on the map. */
    public String mapPlaceId() {
        return map == null ? null : map.mapPlaceId();
    }
}
