package com.wilton.playground.common.api.geo.dto;

import jakarta.validation.constraints.NotBlank;

public record AddressInputGraphQLDto(
        String street,
        @NotBlank String city,
        String state,
        String postalCode,
        @NotBlank String country) {}
