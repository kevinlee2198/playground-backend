package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.geo.dto.PlaceGraphQLDto;
import java.util.List;

public record PlaceSuggestionsGraphQLDto(List<Suggestion> places, boolean mapFailed) {

    public record Suggestion(PlaceGraphQLDto place, String mapPlaceId) {}
}
