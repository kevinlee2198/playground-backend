package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record PlaceInputGraphQLDto(@NotNull @Valid OwnPlaceInputGraphQLDto own) {}
