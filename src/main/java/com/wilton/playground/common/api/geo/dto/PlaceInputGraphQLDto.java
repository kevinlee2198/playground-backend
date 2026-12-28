package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.Valid;

public record PlaceInputGraphQLDto(Long venueId, @Valid OwnPlaceInputGraphQLDto own) {}
