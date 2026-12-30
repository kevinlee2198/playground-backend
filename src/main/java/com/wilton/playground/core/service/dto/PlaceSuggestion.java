package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.PlaceDetails;

public record PlaceSuggestion(PlaceDetails place, String mapPlaceId) {}
