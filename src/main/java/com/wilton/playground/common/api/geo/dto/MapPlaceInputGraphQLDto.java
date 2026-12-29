package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MapPlaceInputGraphQLDto(
        @NotBlank @Size(max = 2500) String mapPlaceId,
        @Valid OwnPlaceInputGraphQLDto place) {}
