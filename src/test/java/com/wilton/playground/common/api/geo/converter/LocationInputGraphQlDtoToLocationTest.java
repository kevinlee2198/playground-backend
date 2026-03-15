package com.wilton.playground.common.api.geo.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.AddressInputGraphQLDto;
import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Location;
import org.junit.jupiter.api.Test;

class LocationInputGraphQlDtoToLocationTest {

    private final LocationInputGraphQlDtoToLocation converter = new LocationInputGraphQlDtoToLocation();

    @Test
    void convert_nullState_domainAddressHasNullState() {
        AddressInputGraphQLDto addressInput = new AddressInputGraphQLDto("123 Main St", "Chicago", null, "60601", "US");
        LocationInputGraphQLDto input = new LocationInputGraphQLDto(null, addressInput, null);

        Location result = converter.convert(input);

        assertThat(result.getAddress().getState()).isNull();
    }

    @Test
    void convert_populatedState_domainAddressPreservesState() {
        AddressInputGraphQLDto addressInput = new AddressInputGraphQLDto("123 Main St", "Chicago", "IL", "60601", "US");
        LocationInputGraphQLDto input = new LocationInputGraphQLDto(null, addressInput, null);

        Location result = converter.convert(input);

        assertThat(result.getAddress().getState()).isEqualTo("IL");
    }
}
