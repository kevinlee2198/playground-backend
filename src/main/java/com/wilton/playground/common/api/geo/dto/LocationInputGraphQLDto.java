package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.constraints.NotNull;

public record LocationInputGraphQLDto(
        Long id, String name, @NotNull AddressInputGraphQLDto address, CoordinatesInputGraphQLDto coordinates) {}
