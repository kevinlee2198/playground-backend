package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.constraints.NotEmpty;

public record AddressInputGraphQLDto(
        String street,
        @NotEmpty String city,
        @NotEmpty String state,
        String postalCode,
        @NotEmpty String country) {}
