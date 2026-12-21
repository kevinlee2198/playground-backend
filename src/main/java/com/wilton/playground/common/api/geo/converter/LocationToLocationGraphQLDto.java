package com.wilton.playground.common.api.geo.converter;

import com.wilton.playground.common.api.geo.dto.AddressGraphQLDto;
import com.wilton.playground.common.api.geo.dto.CoordinatesGraphQLDto;
import com.wilton.playground.common.api.geo.dto.LocationGraphQLDto;
import com.wilton.playground.common.domain.geo.Location;
import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.util.StringUtils;

public class LocationToLocationGraphQLDto implements Converter<Location, LocationGraphQLDto> {
    @Override
    public LocationGraphQLDto convert(Location source) {
        LocationGraphQLDto destination = new LocationGraphQLDto();
        destination.setId(source.getId());
        destination.setName(source.getName());

        AddressGraphQLDto address = new AddressGraphQLDto();
        address.setStreet(emptyToNull(source.getAddress().getStreet()));
        address.setCity(source.getAddress().getCity());
        address.setState(emptyToNull(source.getAddress().getState()));
        address.setCountry(source.getAddress().getCountry());
        address.setPostalCode(emptyToNull(source.getAddress().getPostalCode()));
        destination.setAddress(address);

        if (source.getGeo() != null) {
            CoordinatesGraphQLDto coordinates = new CoordinatesGraphQLDto();
            coordinates.setLongitude(source.getGeo().getX());
            coordinates.setLatitude(source.getGeo().getY());
            destination.setCoordinates(coordinates);
        }

        return destination;
    }

    private static @Nullable String emptyToNull(@Nullable String value) {
        return StringUtils.hasLength(value) ? value : null;
    }
}
