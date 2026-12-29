package com.wilton.playground.common.api.geo.dto;

import com.wilton.playground.common.domain.geo.Address;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AddressInputGraphQLDto(
        @Size(max = Address.MAX_STREET_LENGTH) String street,
        @NotBlank @Size(max = Address.MAX_CITY_LENGTH) String city,
        @Size(max = Address.MAX_STATE_LENGTH) String state,
        @Size(max = Address.MAX_POSTAL_CODE_LENGTH) String postalCode,
        @NotBlank @Size(max = Address.MAX_COUNTRY_LENGTH) String country) {}
