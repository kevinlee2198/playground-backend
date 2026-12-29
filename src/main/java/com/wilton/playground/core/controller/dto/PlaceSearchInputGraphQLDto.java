package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

public record PlaceSearchInputGraphQLDto(
        @Size(max = 200) String text, @Valid CoordinatesInputGraphQLDto near) {}
