package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.PlaceDetails;

/**
 * A place that a search offers, without a court.
 *
 * @param mapPlaceId the map's id of a place that may become a venue; null for every other place
 */
public record PlaceSuggestion(PlaceDetails place, String mapPlaceId) {}
