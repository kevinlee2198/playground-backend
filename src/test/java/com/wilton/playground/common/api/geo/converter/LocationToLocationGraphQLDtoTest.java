package com.wilton.playground.common.api.geo.converter;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.api.geo.dto.LocationGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Location;
import org.junit.jupiter.api.Test;

class LocationToLocationGraphQLDtoTest {

    private final LocationToLocationGraphQLDto converter = new LocationToLocationGraphQLDto();

    @Test
    void convert_emptyStreetAndPostalCode_returnsNull() {
        Location location = new Location();
        location.setId(1L);
        location.setName("Palo Alto Court");

        Address address = new Address();
        address.setStreet("");
        address.setCity("Palo Alto");
        address.setState("California");
        address.setPostalCode("");
        address.setCountry("United States");
        location.setAddress(address);

        LocationGraphQLDto result = converter.convert(location);

        assertThat(result.getAddress().getStreet()).isNull();
        assertThat(result.getAddress().getCity()).isEqualTo("Palo Alto");
        assertThat(result.getAddress().getState()).isEqualTo("California");
        assertThat(result.getAddress().getPostalCode()).isNull();
        assertThat(result.getAddress().getCountry()).isEqualTo("United States");
    }

    @Test
    void convert_populatedStreetAndPostalCode_preservesValues() {
        Location location = new Location();
        location.setId(2L);

        Address address = new Address();
        address.setStreet("123 Main St");
        address.setCity("Springfield");
        address.setState("IL");
        address.setPostalCode("62701");
        address.setCountry("US");
        location.setAddress(address);

        LocationGraphQLDto result = converter.convert(location);

        assertThat(result.getAddress().getStreet()).isEqualTo("123 Main St");
        assertThat(result.getAddress().getPostalCode()).isEqualTo("62701");
    }
}
