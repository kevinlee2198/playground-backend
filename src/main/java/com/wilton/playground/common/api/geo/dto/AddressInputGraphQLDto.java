package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.constraints.NotEmpty;

public record AddressInputGraphQLDto(
        @NotEmpty String street,
        @NotEmpty String city,
        @NotEmpty String state,
        @NotEmpty String postalCode,
        @NotEmpty String country) {}
