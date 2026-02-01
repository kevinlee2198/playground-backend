package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.geo.dto.LocationInputGraphQLDto;
import com.wilton.playground.common.domain.geo.Address;
import com.wilton.playground.common.domain.geo.Location;
import org.springframework.core.convert.converter.Converter;

public class LocationInputGraphQlDtoToLocation implements Converter<LocationInputGraphQLDto, Location> {
    @Override
    public Location convert(LocationInputGraphQLDto source) {
        Location location = new Location();
        location.setId(source.id());
        location.setName(source.name());

        if (source.address() != null) {
            Address address = new Address();
            address.setStreet(source.address().street());
            address.setCity(source.address().city());
            address.setState(source.address().state());
            address.setCountry(source.address().country());
            address.setPostalCode(source.address().postalCode());
            location.setAddress(address);
        }

        return location;
    }
}
